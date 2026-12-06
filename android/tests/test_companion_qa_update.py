# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import hashlib
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from verify_companion_qa_update import QA_PACKAGE, compare


class OfflineUpdateCheck(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.old = Path(tmp.name) / "old.apk"
        self.new = Path(tmp.name) / "new.apk"
        self.old.write_bytes(b"old fixture")
        self.new.write_bytes(b"new fixture")
        self.sha = {p: hashlib.sha256(p.read_bytes()).hexdigest() for p in (self.old, self.new)}
        self.package = QA_PACKAGE
        self.versions = {self.old: 2, self.new: 3}
        self.signers = {self.old: "1" * 64, self.new: "1" * 64}
        self.calls = []
        self.signature_error = False
        self.multi_signer = False

    def tool(self, *args):
        self.calls.append(args)
        apk = Path(args[-1])
        if args[0] == "aapt2":
            self.assertEqual(args[1:3], ("dump", "badging"))
            package = self.package if apk == self.new else QA_PACKAGE
            return f"package: name='{package}' versionCode='{self.versions[apk]}'\n"
        self.assertEqual(args[:5], ("java", "-jar", "sdk.jar", "verify", "--print-certs"))
        if self.signature_error:
            raise subprocess.CalledProcessError(1, args)
        leaf = f"Signer #1 certificate SHA-256 digest: {self.signers[apk]}\n"
        extra = f"Signer #2 certificate SHA-256 digest: {'3' * 64}\n" if self.multi_signer else ""
        return leaf + extra + f"Source Stamp Signer certificate SHA-256 digest: {'4' * 64}\n"

    def compare_pair(self):
        return compare(self.old, self.sha[self.old], self.new, self.sha[self.new],
                       "aapt2", "sdk.jar", self.tool)

    def test_match(self):
        self.assertEqual((2, 3), self.compare_pair())

    def test_match_same_version_code(self):
        self.versions[self.new] = 2
        self.assertEqual((2, 2), self.compare_pair())

    def test_authentic_bytes_are_required_before_tools_run(self):
        self.new.write_bytes(b"not from the manifest")
        with self.assertRaisesRegex(ValueError, "does not match"):
            self.compare_pair()
        self.assertEqual([], self.calls)

    def test_production_package_is_rejected_even_with_matching_signer(self):
        self.package = "org.gr2port.android"
        with self.assertRaisesRegex(ValueError, "not the isolated"):
            self.compare_pair()

    def test_different_signer_is_rejected_despite_shared_source_stamp(self):
        self.signers[self.new] = "2" * 64
        with self.assertRaisesRegex(ValueError, "different APK signing certificates"):
            self.compare_pair()

    def test_multi_signer_fails_closed(self):
        self.multi_signer = True
        with self.assertRaisesRegex(ValueError, "single verified APK signer"):
            self.compare_pair()

    def test_bad_signature_fails_closed(self):
        self.signature_error = True
        with self.assertRaises(subprocess.CalledProcessError):
            self.compare_pair()

    def test_version_downgrade_is_rejected(self):
        self.versions[self.new] = 1
        with self.assertRaisesRegex(ValueError, "version code is older"):
            self.compare_pair()


if __name__ == "__main__":
    unittest.main()
