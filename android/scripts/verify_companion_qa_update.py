#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Compare verified Companion QA APKs offline before considering an in-place update."""

import argparse
import hashlib
from pathlib import Path
import re
import subprocess

from verify_companion_qa import QA_PACKAGE, SHA256


PACKAGE = re.compile(r"^package: name='([^']+)' versionCode='([0-9]+)'", re.MULTILINE)
SIGNER = re.compile(r"^Signer #([0-9]+) certificate SHA-256 digest: ([0-9a-f]{64})\s*$",
                    re.MULTILINE | re.IGNORECASE)


def run(*args):
    return subprocess.check_output(args, stdin=subprocess.DEVNULL,
                                   stderr=subprocess.STDOUT, timeout=90).decode("utf-8")


def check_digest(apk, expected):
    if not SHA256.fullmatch(expected):
        raise ValueError("expected an APK SHA-256 from its build manifest")
    digest = hashlib.sha256()
    with apk.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    if digest.hexdigest() != expected:
        raise ValueError("APK does not match its build manifest SHA-256")


def apk_identity(apk, aapt2, apksigner_jar, run_tool):
    package = PACKAGE.findall(run_tool(aapt2, "dump", "badging", str(apk)))
    if len(package) != 1 or package[0][0] != QA_PACKAGE:
        raise ValueError("APK is not the isolated Companion QA package")
    verified = run_tool("java", "-jar", apksigner_jar, "verify", "--print-certs", str(apk))
    signers = SIGNER.findall(verified)
    # Use the APK signer, not the source stamp or unverified certificate metadata.
    if len(signers) != 1 or signers[0][0] != "1":
        raise ValueError("could not establish a single verified APK signer")
    return int(package[0][1]), signers[0][1].lower()


def compare(installed, installed_sha, candidate, candidate_sha, aapt2, apksigner_jar,
            run_tool=run):
    check_digest(installed, installed_sha)
    check_digest(candidate, candidate_sha)
    old_version, old_signer = apk_identity(installed, aapt2, apksigner_jar, run_tool)
    new_version, new_signer = apk_identity(candidate, aapt2, apksigner_jar, run_tool)
    if old_signer != new_signer:
        raise ValueError("different APK signing certificates; keep the prepared QA installation")
    if new_version < old_version:
        raise ValueError("candidate version code is older; keep the prepared QA installation")
    return old_version, new_version


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--installed-apk", type=Path, required=True,
                        help="Original artifact for the verified installed APK, not a device path")
    parser.add_argument("--installed-sha256", required=True)
    parser.add_argument("--candidate-apk", type=Path, required=True)
    parser.add_argument("--candidate-sha256", required=True)
    parser.add_argument("--aapt2", default="aapt2")
    parser.add_argument("--apksigner-jar", required=True)
    args = parser.parse_args()
    try:
        old, new = compare(args.installed_apk, args.installed_sha256.lower(),
                           args.candidate_apk, args.candidate_sha256.lower(),
                           args.aapt2, args.apksigner_jar)
    except (ValueError, OSError, subprocess.SubprocessError) as exc:
        # Do not print SDK command paths or captured APK metadata.
        reason = str(exc) if isinstance(exc, ValueError) else "could not read or verify both APKs"
        parser.exit(1, f"Companion QA update check failed: {reason}\n")
    print(f"Verified the isolated QA package and matching APK signer (version {old} to {new}).")
    print("Offline check only. No device was accessed and no APK was installed.")


if __name__ == "__main__":
    main()
