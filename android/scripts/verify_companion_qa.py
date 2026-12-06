#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Verify the isolated Companion QA package and its exact build without changing the device."""

import argparse
import re
import subprocess

QA_PACKAGE = "org.gr2port.android.companionqa"
SHA256 = re.compile(r"[0-9a-f]{64}")
BASE_APK = re.compile(r"package:(/data/app/[-\w./~=]+/base\.apk)")
PRIVATE_ROOT = re.compile(r"/data/(?:user/[0-9]+|data)/" + re.escape(QA_PACKAGE))


def read(adb, *parts):
    return subprocess.check_output([*adb, "shell", "-T", *parts], timeout=15).decode(
        "utf-8", errors="strict").strip()


def verify(adb, expected, read_device=read):
    """Read-only. No installs, starts, input, saves or production app paths."""
    if not SHA256.fullmatch(expected):
        raise ValueError("expected APK SHA-256 must be 64 lowercase hexadecimal digits")
    if read_device(adb, "getprop", "ro.product.model") != "AYN Thor":
        raise ValueError("selected device does not identify as an AYN Thor")
    match = BASE_APK.fullmatch(read_device(adb, "pm", "path", QA_PACKAGE))
    if not match or not match[1].split("/")[-2].startswith(QA_PACKAGE + "-"):
        raise ValueError("expected exactly one isolated Companion QA base APK")
    apk = match[1]
    if any(part in (".", "..") for part in apk.split("/")):
        raise ValueError("unrecognized isolated APK path")
    private = read_device(adb, "run-as", QA_PACKAGE, "pwd")
    if not PRIVATE_ROOT.fullmatch(private):
        raise ValueError("could not verify the isolated debuggable app's private sandbox")
    reported = read_device(adb, "sha256sum", apk).split(maxsplit=1)
    if len(reported) != 2 or reported[1].strip() != apk or reported[0] != expected:
        raise ValueError("installed QA APK does not match the expected SHA-256")
    android = read_device(adb, "getprop", "ro.build.version.release")
    if not re.fullmatch(r"[0-9]+(?:\.[0-9]+)*", android):
        raise ValueError("unrecognized Android release value")
    return android


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--port", type=int)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk-sha256", required=True)
    args = parser.parse_args()
    if not args.serial.strip() or (args.port is not None and not 1 <= args.port <= 65535):
        parser.error("supply an exact nonempty ADB serial and a valid optional port")
    adb = [args.adb]
    if args.port is not None:
        adb += ["-P", str(args.port)]
    adb += ["-s", args.serial]
    try:
        android = verify(adb, args.apk_sha256.lower())
    except (ValueError, subprocess.SubprocessError, OSError, UnicodeError) as exc:
        parser.exit(1, f"Companion QA preflight failed: {exc}\n")
    print(f"Verified {QA_PACKAGE} on AYN Thor Android {android}; APK SHA-256 matches.")


if __name__ == "__main__":
    main()
