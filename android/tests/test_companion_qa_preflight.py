# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from verify_companion_qa import QA_PACKAGE, verify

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


if __name__ == "__main__":
    unittest.main()
