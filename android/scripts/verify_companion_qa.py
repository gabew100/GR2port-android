#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Verify the isolated Companion QA package and its exact build without changing the device."""

import argparse
import re
import shlex
import subprocess

QA_PACKAGE = "org.gr2port.android.companionqa"
SHA256 = re.compile(r"[0-9a-f]{64}")
BASE_APK = re.compile(r"package:(/data/app/[-\w./~=]+/base\.apk)")
PRIVATE_ROOT = re.compile(r"/data/(?:user/[0-9]+|data)/" + re.escape(QA_PACKAGE))
TITLE_ID = re.compile(r"CUSA[0-9]{5}")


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


def verify_fixture(adb, title, read_device=read, *, base_sha256=None, patch_sha256=None):
    """Probe known QA paths only; call after verify(), without launching the game."""
    if not TITLE_ID.fullmatch(title):
        raise ValueError("expected a title ID such as CUSA03694")
    for label, digest in (("base", base_sha256), ("patch", patch_sha256)):
        if digest is not None and not SHA256.fullmatch(digest):
            raise ValueError(f"expected a lowercase {label} metadata SHA-256")
    external = f"/sdcard/Android/data/{QA_PACKAGE}/files"
    private = read_device(adb, "run-as", QA_PACKAGE, "pwd")
    if not PRIVATE_ROOT.fullmatch(private):
        raise ValueError("could not verify the isolated QA fixture sandbox")
    storage = read_device(adb, "run-as", QA_PACKAGE, "readlink", "-f", "/sdcard")
    if not re.fullmatch(r"/(?:storage/emulated/[0-9]+|mnt/user/[0-9]+/primary)", storage):
        raise ValueError("unrecognized external storage root")
    resolved = storage + external.removeprefix("/sdcard")
    canonical_private = read_device(adb, "run-as", QA_PACKAGE, "readlink", "-f", private)
    user_zero = {f"/data/data/{QA_PACKAGE}", f"/data/user/0/{QA_PACKAGE}"}
    if canonical_private != private and not {private, canonical_private} <= user_zero:
        raise ValueError("redirected private QA fixture sandbox")
    save = f"{canonical_private}/files/GR2port/savedata/{title}"
    # Android's shell receives a command string. Quote the complete inner
    # script once, and accept only the two layouts we actually stage.
    script = f"""
set -eu
inside() {{ [ "$(readlink -f "$1")" = "$2" ]; }}
meta() {{ inside "$1" "$2" && [ -f "$1" ] && [ -r "$1" ] && [ -s "$1" ]; }}
inside '{external}' '{resolved}'
if [ -d '{external}/game-import' ]; then
    game='{external}/game-import'; canonical='{resolved}/game-import'; update='{title}-patch'
elif [ ! -L '{external}/game-import' ]; then
    game='{external}/game'; canonical='{resolved}/game'; update='{title}-patch-1.11'
else
    exit 1
fi
base_meta="$game/{title}/sce_sys/param.sfo"
meta "$base_meta" "$canonical/{title}/sce_sys/param.sfo"
patch_meta="$game/$update/sce_sys/param.sfo"
meta "$patch_meta" "$canonical/$update/sce_sys/param.sfo"
match_digest() {{
    [ -n "$2" ] || return 0
    [ "$(wc -c < "$1")" -le 65536 ] || exit 1
    digest=$(sha256sum "$1") || exit 1
    [ "${{digest%% *}}" = "$2" ] || exit "$3"
}}
match_digest "$base_meta" '{base_sha256 or ""}' 43
match_digest "$patch_meta" '{patch_sha256 or ""}' 42
[ -d '{save}' ]
inside '{save}' '{save}'
n=0
for folder in '{save}'/data[0-9][0-9][0-9][0-9]; do
    [ ! -L "$folder" ] || exit 1
    if [ -d "$folder" ]; then
        meta "$folder/sce_sys/param.sfo" "$folder/sce_sys/param.sfo"
        n=$((n+1))
    fi
done
printf '%s\\n' "$n"
"""
    try:
        count = read_device(adb, "run-as", QA_PACKAGE, "sh", "-c", shlex.quote(script))
    except subprocess.CalledProcessError as exc:
        if base_sha256 is not None and exc.returncode == 43:
            raise ValueError("QA base metadata differs from the expected fixture") from exc
        if patch_sha256 is not None and exc.returncode == 42:
            raise ValueError("QA patch metadata differs from the expected fixture") from exc
        raise ValueError("missing or redirected QA game or save metadata, or game metadata exceeds size limit") from exc
    if not re.fullmatch(r"[1-9][0-9]{0,3}", count):
        raise ValueError("no verified QA save slots for the requested title")
    return int(count)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--port", type=int)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk-sha256", required=True)
    parser.add_argument("--fixture-title",
                        help="Also check the isolated game's files and save slots for this title ID")
    parser.add_argument("--base-metadata-sha256",
                        help="Compare the isolated base param.sfo with a known fixture digest")
    parser.add_argument("--patch-metadata-sha256",
                        help="Compare the isolated update param.sfo with a known fixture digest")
    args = parser.parse_args()
    if not args.serial.strip() or (args.port is not None and not 1 <= args.port <= 65535):
        parser.error("supply an exact nonempty ADB serial and a valid optional port")
    if args.fixture_title and not TITLE_ID.fullmatch(args.fixture_title):
        parser.error("--fixture-title must be CUSA followed by five digits")
    base = args.base_metadata_sha256
    patch = args.patch_metadata_sha256
    for label, digest in (("base", base), ("patch", patch)):
        if digest is not None and (not args.fixture_title or not SHA256.fullmatch(digest.lower())):
            parser.error(f"--{label}-metadata-sha256 requires --fixture-title and a SHA-256 digest")
    adb = [args.adb]
    if args.port is not None:
        adb += ["-P", str(args.port)]
    adb += ["-s", args.serial]
    try:
        android = verify(adb, args.apk_sha256.lower())
        slots = (verify_fixture(adb, args.fixture_title, base_sha256=base.lower() if base else None,
                                patch_sha256=patch.lower() if patch else None)
                 if args.fixture_title else None)
    except (ValueError, subprocess.SubprocessError, OSError, UnicodeError) as exc:
        parser.exit(1, f"Companion QA preflight failed: {exc}\n")
    print(f"Verified {QA_PACKAGE} on AYN Thor Android {android}; APK SHA-256 matches.")
    if slots is not None:
        print(f"Found isolated {args.fixture_title} base/update metadata and {slots} save slots.")
    if base is not None:
        print("Installed QA base metadata matches the expected fixture.")
    if patch is not None:
        print("Installed QA patch metadata matches the expected fixture.")


if __name__ == "__main__":
    main()
