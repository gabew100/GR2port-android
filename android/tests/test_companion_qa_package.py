# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import hashlib
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree

ANDROID_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ANDROID_DIR / "scripts"))
from package_game import (ANDROID, COMPANION_QA_ID, COMPANION_QA_LABEL, PRODUCTION_ID,
                          COMPANION_QA_KEY_NAME, configure_manifest, select_debug_key, verify_qa_badging)

from verify_companion_qa_update import compare


def fixture():
    return ElementTree.parse(ANDROID_DIR / "app" / "AndroidManifest.xml")


class CompanionQaPackageTest(unittest.TestCase):
    def test_local_qa_key_persists_across_build_directories(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            key = root / COMPANION_QA_KEY_NAME
            key.write_bytes(b"synthetic fixture")
            for folder in ("first", "next"):
                apk = root / folder / "gr2port-companion-qa.apk"
                self.assertEqual((key.resolve(), False),
                                 select_debug_key(apk, companion_qa=True, qa_key=key))
                self.assertEqual((apk.parent / COMPANION_QA_KEY_NAME, True),
                                 select_debug_key(apk, companion_qa=True))
                self.assertEqual((apk.parent / "gr2-game-debug.keystore", True),
                                 select_debug_key(apk))
            self.assertEqual(key.read_bytes(), b"synthetic fixture")

    def test_local_qa_key_refuses_missing_wrong_mode_and_output_collision(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            key = root / COMPANION_QA_KEY_NAME
            apk = root / "out.apk"
            with self.assertRaisesRegex(ValueError, "existing regular"):
                select_debug_key(apk, companion_qa=True, qa_key=key)
            key.write_bytes(b"synthetic fixture")
            for release in (False, True):
                with self.assertRaisesRegex(ValueError, "only for"):
                    select_debug_key(apk, unsigned_release=release, qa_key=key)
            wrong = root / "gr2-game-debug.keystore"
            wrong.write_bytes(b"not a QA key")
            with self.assertRaisesRegex(ValueError, "existing regular"):
                select_debug_key(apk, companion_qa=True, qa_key=wrong)
            with self.assertRaisesRegex(ValueError, "overwrite"):
                select_debug_key(key, companion_qa=True, qa_key=key)
            self.assertFalse(apk.exists())

    def test_production_semantics_unchanged(self):
        for release in (False, True):
            with self.subTest(release=release):
                source, tree = fixture(), fixture()
                configure_manifest(tree, 17, "test", unsigned_release=release)
                original = source.getroot()
                original.set(ANDROID + "versionCode", "17")
                original.set(ANDROID + "versionName", "test")
                if release:
                    original.find("application").set(ANDROID + "debuggable", "false")
                self.assertEqual(ElementTree.tostring(tree.getroot()), ElementTree.tostring(original))

    def test_qa_has_distinct_uid_namespace_label_and_explicit_components(self):
        tree = fixture()
        configure_manifest(tree, 4, "test", companion_qa=True)
        root = tree.getroot()
        app = root.find("application")
        self.assertEqual(root.get("package"), COMPANION_QA_ID)
        self.assertNotEqual(COMPANION_QA_ID, PRODUCTION_ID)
        self.assertEqual(app.get(ANDROID + "label"), COMPANION_QA_LABEL)
        self.assertEqual(app.get(ANDROID + "allowBackup"), "false")
        self.assertEqual({el.get(ANDROID + "name") for el in app.findall("activity")},
                         {PRODUCTION_ID + "." + activity for activity in
                          ("GameActivity", "SetupActivity", "RestartActivity")})
        self.assertEqual([el.get(ANDROID + "name") for el in app.findall("activity")
                          if el.get(ANDROID + "process") == ":restart"],
                         [PRODUCTION_ID + ".RestartActivity"])

    def test_refuses_unreviewed_identity_or_intent(self):
        for mutate in (
            lambda root, app: root.set("package", "com.example.other"),
            lambda root, app: root.set(ANDROID + "sharedUserId", "org.example.shared"),
            lambda root, app: ElementTree.SubElement(app, "provider"),
            lambda root, app: app.set(ANDROID + "process", PRODUCTION_ID),
            lambda root, app: app.set(ANDROID + "taskAffinity", PRODUCTION_ID),
            lambda root, app: ElementTree.SubElement(app.find("activity/intent-filter"), "data"),
            lambda root, app: app.findall("activity")[1].set(ANDROID + "exported", "true"),
        ):
            tree = fixture()
            mutate(tree.getroot(), tree.getroot().find("application"))
            with self.assertRaises(ValueError):
                configure_manifest(tree, 1, "test", companion_qa=True)
        with self.assertRaises(ValueError):
            configure_manifest(fixture(), 1, "test", unsigned_release=True, companion_qa=True)

    def test_final_link_identity_is_verified(self):
        report = (f"package: name='{COMPANION_QA_ID}' versionCode='1'\n"
                  f"application-label:'{COMPANION_QA_LABEL}'\n"
                  f"launchable-activity: name='{PRODUCTION_ID}.SetupActivity' label='' icon=''\n")
        verify_qa_badging(report)
        for original, wrong in [(COMPANION_QA_ID, PRODUCTION_ID),
                                (COMPANION_QA_LABEL, "GR2port"),
                                ("SetupActivity", "OtherActivity")]:
            with self.assertRaises(ValueError):
                verify_qa_badging(report.replace(original, wrong))


@unittest.skipUnless(os.environ.get("GR2_QA_SIGNING_SDK") and os.environ.get("ANDROID_JAR"),
                     "requires aapt2, apksigner.jar, Android platform jar and JDK")
class CompanionQaLocalSigningTest(unittest.TestCase):
    """Exercise real SDK tools on manifest-only APKs, never a device or developer key."""

    def test_pinned_local_key_allows_newer_apk_and_rejects_wrong_signer(self):
        sdk = Path(os.environ["GR2_QA_SIGNING_SDK"])
        aapt = sdk / ("aapt2.exe" if os.name == "nt" else "aapt2")
        signer = sdk / "lib" / "apksigner.jar"
        platform = Path(os.environ["ANDROID_JAR"])

        def run(*args):
            result = subprocess.run(args, stdin=subprocess.DEVNULL, capture_output=True,
                                    timeout=45, text=True, encoding="utf-8")
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)

        def digest(path):
            return hashlib.sha256(path.read_bytes()).hexdigest()

        def make_key(folder):
            folder.mkdir()
            path = folder / COMPANION_QA_KEY_NAME
            run("keytool", "-genkeypair", "-keystore", path, "-storepass", "android",
                "-keypass", "android", "-alias", "androiddebugkey", "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "1", "-dname", "CN=Companion QA Test")
            return path

        def make_apk(folder, version, qa_key):
            folder.mkdir()
            apk = folder / "companion-qa.apk"
            manifest = folder / "AndroidManifest.xml"
            manifest.write_text(
                f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" '
                f'package="{COMPANION_QA_ID}" android:versionCode="{version}">'
                '<uses-sdk android:minSdkVersion="33" />'
                '<application android:label="Companion QA test" android:debuggable="true" />'
                '</manifest>', encoding="utf-8")
            raw = folder / "unsigned.apk"
            run(aapt, "link", "-I", platform, "--manifest", manifest, "-o", raw)
            key, created = select_debug_key(apk, companion_qa=True, qa_key=qa_key)
            self.assertFalse(created)
            run("java", "-jar", signer, "sign", "--ks", key, "--ks-key-alias", "androiddebugkey",
                "--ks-pass", "pass:android", "--key-pass", "pass:android", "--out", apk, raw)
            return apk

        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            stable = make_key(root / "stable")
            other = make_key(root / "unrelated")
            before = digest(stable)
            old = make_apk(root / "first", 1, stable)
            new = make_apk(root / "next", 2, stable)
            wrong = make_apk(root / "other", 3, other)
            self.assertEqual((1, 2), compare(old, digest(old), new, digest(new), str(aapt), str(signer)))
            with self.assertRaisesRegex(ValueError, "different APK signing certificates"):
                compare(old, digest(old), wrong, digest(wrong), str(aapt), str(signer))
            with self.assertRaisesRegex(ValueError, "candidate version code is older"):
                compare(new, digest(new), old, digest(old), str(aapt), str(signer))
            self.assertEqual(before, digest(stable))


if __name__ == "__main__":
    unittest.main()
