# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import hashlib
import os
import sys
import shlex
import subprocess
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from verify_companion_qa import QA_PACKAGE, verify, verify_fixture

SHA = "b" * 64
APK = f"/data/app/~~token/{QA_PACKAGE}-token/base.apk"
PROBE = ["adb", "-P", "5039", "-s", "test-device"]


class Preflight(unittest.TestCase):
    def setUp(self):
        self.calls = []
        self.reply = {
            ("getprop", "ro.product.model"): "AYN Thor",
            ("pm", "path", QA_PACKAGE): f"package:{APK}",
            ("run-as", QA_PACKAGE, "pwd"): f"/data/user/0/{QA_PACKAGE}",
            ("sha256sum", APK): f"{SHA}  {APK}",
            ("getprop", "ro.build.version.release"): "13",
        }

    def read(self, adb, *args):
        self.assertEqual(PROBE, adb)
        self.calls.append(args)
        return self.reply[args]

    def test_verified_isolated_app_without_changes(self):
        self.assertEqual("13", verify(PROBE, SHA, self.read))
        self.assertEqual(list(self.reply), self.calls)

    def test_non_thor_is_not_inspected(self):
        self.reply[("getprop", "ro.product.model")] = "Another Device"
        with self.assertRaisesRegex(ValueError, "AYN Thor"):
            verify(PROBE, SHA, self.read)
        self.assertEqual([("getprop", "ro.product.model")], self.calls)

    def test_wrong_package_or_multiple_apks_cannot_be_hashed(self):
        for value in (f"package:{APK}\npackage:{APK}",
                      "package:/data/app/org.gr2port.android-token/base.apk",
                      "package:/data/app/wrong/base.apk",
                      f"package:/data/app/../{QA_PACKAGE}-token/base.apk"):
            with self.subTest(value=value):
                self.calls.clear()
                self.reply[("pm", "path", QA_PACKAGE)] = value
                with self.assertRaises(ValueError):
                    verify(PROBE, SHA, self.read)
                self.assertEqual(2, len(self.calls))

    def test_nonisolated_sandbox_and_mismatch_fail(self):
        self.reply[("run-as", QA_PACKAGE, "pwd")] = "/data/user/0/org.gr2port.android"
        with self.assertRaisesRegex(ValueError, "sandbox"):
            verify(PROBE, SHA, self.read)
        self.assertNotIn(("sha256sum", APK), self.calls)
        self.reply[("run-as", QA_PACKAGE, "pwd")] = f"/data/data/{QA_PACKAGE}"
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            verify(PROBE, "a" * 64, self.read)

    def test_fixture_probe_is_scoped_and_reports_only_count(self):
        package = ("run-as", QA_PACKAGE)
        private = f"/data/user/0/{QA_PACKAGE}"
        canonical = f"/data/data/{QA_PACKAGE}"
        self.reply[(*package, "readlink", "-f", "/sdcard")] = "/storage/emulated/0"
        self.reply[(*package, "readlink", "-f", private)] = canonical

        def fixture_read(adb, *args):
            if args[:4] == (*package, "sh", "-c"):
                script, = shlex.split(args[-1])
                self.assertIn(f"{canonical}/files/GR2port/savedata/CUSA03694", script)
                self.assertIn(f"/sdcard/Android/data/{QA_PACKAGE}/files", script)
                self.assertNotIn("/org.gr2port.android/", script)
                self.assertNotRegex(script, r"\b(cat|mv|rm|mkdir|cp)\b")
                return "12"
            return self.read(adb, *args)

        self.assertEqual(12, verify_fixture(PROBE, "CUSA03694", fixture_read))

    def test_fixture_probe_rejects_untrusted_title_or_redirected_private_root(self):
        with self.assertRaisesRegex(ValueError, "title ID"):
            verify_fixture(PROBE, "CUSA03694/../", self.read)
        self.assertEqual([], self.calls)
        with self.assertRaisesRegex(ValueError, "metadata SHA-256"):
            verify_fixture(PROBE, "CUSA03694", self.read, patch_sha256="invalid")
        self.assertEqual([], self.calls)
        package = ("run-as", QA_PACKAGE)
        private = f"/data/user/0/{QA_PACKAGE}"
        self.reply[(*package, "readlink", "-f", "/sdcard")] = "/storage/emulated/0"
        self.reply[(*package, "readlink", "-f", private)] = f"/data/user/1/{QA_PACKAGE}"
        with self.assertRaisesRegex(ValueError, "redirected"):
            verify_fixture(PROBE, "CUSA03694", self.read)

    def test_fixture_probe_refuses_missing_or_unexpected_slot_count(self):
        package = ("run-as", QA_PACKAGE)
        private = f"/data/user/0/{QA_PACKAGE}"
        self.reply[(*package, "readlink", "-f", "/sdcard")] = "/storage/emulated/0"
        self.reply[(*package, "readlink", "-f", private)] = private
        for answer, message in (("0", "no verified"), ("12 extra", "no verified"),
                                (None, "missing or redirected")):
            with self.subTest(answer=answer):
                def fixture_read(adb, *args):
                    if args[:4] == (*package, "sh", "-c"):
                        if answer is None:
                            raise subprocess.CalledProcessError(1, args)
                        return answer
                    return self.read(adb, *args)

                with self.assertRaisesRegex(ValueError, message):
                    verify_fixture(PROBE, "CUSA03694", fixture_read)


@unittest.skipUnless(os.name == "posix", "requires a POSIX shell and symlinks")
class FixtureShell(unittest.TestCase):
    title = "CUSA03694"
    package = ("run-as", QA_PACKAGE)
    private = f"/data/user/0/{QA_PACKAGE}"
    storage = "/storage/emulated/0"

    def setUp(self):
        scratch = tempfile.TemporaryDirectory(prefix="companion-qa-")
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name).resolve()
        self.external = self.root / "storage" / "Android" / "data" / QA_PACKAGE / "files"
        (self.root / "sdcard").symlink_to(self.root / "storage", target_is_directory=True)
        self.saves = self.root / "private" / "files" / "GR2port" / "savedata" / self.title
        self.write_metadata(self.saves / "data0001")

    @staticmethod
    def write_metadata(folder):
        metadata = folder / "sce_sys" / "param.sfo"
        metadata.parent.mkdir(parents=True, exist_ok=True)
        metadata.write_bytes(b"fixture")
        return metadata

    def add_game(self, imported):
        folder = self.external / ("game-import" if imported else "game")
        patch = self.title + ("-patch" if imported else "-patch-1.11")
        return self.write_metadata(folder / self.title), self.write_metadata(folder / patch)

    def read(self, adb, *args):
        self.assertEqual(PROBE, adb)
        if args == (*self.package, "pwd"):
            return self.private
        if args == (*self.package, "readlink", "-f", "/sdcard"):
            return self.storage
        if args == (*self.package, "readlink", "-f", self.private):
            return self.private
        self.assertEqual((*self.package, "sh", "-c"), args[:-1])
        script, = shlex.split(args[-1])
        # Keep the exact shell logic and quoting, relocating only the three
        # Android roots into the disposable test fixture.
        for android, local in ((self.private, "private"), (self.storage, "storage"),
                               ("/sdcard", "sdcard")):
            self.assertIn(android, script)
            script = script.replace(android, str(self.root / local))
        return subprocess.check_output(["sh", "-c", script], text=True, timeout=5).strip()

    def probe(self, **options):
        return verify_fixture(PROBE, self.title, self.read, **options)

    def test_exact_patch_metadata_for_staged_and_imported_layouts(self):
        expected = hashlib.sha256(b"fixture").hexdigest()
        for imported in (False, True):
            with self.subTest(imported=imported):
                _, patch = self.add_game(imported=imported)
                self.assertEqual(1, self.probe(patch_sha256=expected))
                patch.write_bytes(b"different fixture")
                with self.assertRaisesRegex(ValueError, "differs from the expected fixture"):
                    self.probe(patch_sha256=expected)

    def test_does_not_hash_oversized_patch_metadata(self):
        _, patch = self.add_game(imported=True)
        payload = b"x" * 65537
        patch.write_bytes(payload)
        with self.assertRaisesRegex(ValueError, "exceeds size limit"):
            self.probe(patch_sha256=hashlib.sha256(payload).hexdigest())

    def test_verify_both_digests_independently_for_each_layout(self):
        expected_base = hashlib.sha256(b"base fixture").hexdigest()
        expected_patch = hashlib.sha256(b"patch fixture").hexdigest()
        for imported in (False, True):
            with self.subTest(imported=imported):
                base, patch = self.add_game(imported)
                base.write_bytes(b"base fixture")
                patch.write_bytes(b"patch fixture")
                self.assertEqual(1, self.probe(base_sha256=expected_base,
                                              patch_sha256=expected_patch))
                with self.assertRaisesRegex(ValueError, "base metadata differs"):
                    self.probe(base_sha256=expected_patch, patch_sha256=expected_patch)
                with self.assertRaisesRegex(ValueError, "patch metadata differs"):
                    self.probe(base_sha256=expected_base, patch_sha256=expected_base)

    def test_does_not_hash_oversized_base_metadata(self):
        base, _ = self.add_game(imported=True)
        payload = b"x" * 65537
        base.write_bytes(payload)
        with self.assertRaisesRegex(ValueError, "exceeds size limit"):
            self.probe(base_sha256=hashlib.sha256(payload).hexdigest())

    def test_staged_and_launcher_import_layouts(self):
        self.add_game(imported=False)
        self.assertEqual(1, self.probe())
        self.add_game(imported=True)
        self.write_metadata(self.saves / "data0012")
        self.write_metadata(self.saves / "notes0002")
        self.assertEqual(2, self.probe())

    def test_incomplete_import_cannot_pass_via_staged_fallback(self):
        self.add_game(imported=False)
        _, patch = self.add_game(imported=True)
        patch.write_bytes(b"")
        with self.assertRaisesRegex(ValueError, "missing or redirected"):
            self.probe()

    def test_redirected_metadata_is_rejected_even_if_readable(self):
        base, patch = self.add_game(imported=True)
        patch.unlink()
        patch.symlink_to(base)
        with self.assertRaisesRegex(ValueError, "missing or redirected"):
            self.probe()

    def test_slot_symlinks_fail_even_when_a_valid_slot_exists(self):
        self.add_game(imported=True)
        link = self.saves / "data0002"
        for target in ("data0001", "missing"):
            with self.subTest(target=target):
                link.symlink_to(target, target_is_directory=True)
                try:
                    with self.assertRaisesRegex(ValueError, "missing or redirected"):
                        self.probe()
                finally:
                    link.unlink()


if __name__ == "__main__":
    unittest.main()
