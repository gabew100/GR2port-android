# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import sys
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree

ANDROID_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ANDROID_DIR / "scripts"))
from package_game import (ANDROID, COMPANION_QA_ID, COMPANION_QA_LABEL, PRODUCTION_ID,
                          COMPANION_QA_KEY_NAME, configure_manifest, select_debug_key, verify_qa_badging)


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


if __name__ == "__main__":
    unittest.main()
