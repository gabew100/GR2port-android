# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import sys
import shlex
import subprocess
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


if __name__ == "__main__":
    unittest.main()
