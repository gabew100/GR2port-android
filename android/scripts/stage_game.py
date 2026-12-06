#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import argparse
from pathlib import Path
import re
import subprocess
import tarfile


PACKAGE = "org.gr2port.android"
QA_PACKAGE = "org.gr2port.android.companionqa"


def main(argv=None):
    parser = argparse.ArgumentParser(description="Stage an extracted PS4 dump for the debug APK")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--companion-qa", action="store_true",
                        help="Stage only to the isolated debuggable Companion QA app")
    parser.add_argument("--adb-shell", action="store_true",
                        help="Use ADB shell when run-as cannot access app external storage")
    parser.add_argument("--resume", action="store_true",
                        help="Reuse existing verified dump folders or completed staging copies")
    parser.add_argument("--title-id", required=True)
    parser.add_argument("--base", required=True, type=Path)
    parser.add_argument("--update", required=True, type=Path)
    args = parser.parse_args(argv)
    if args.companion_qa and (args.adb_shell or not args.serial.strip()):
        parser.error("Companion QA requires an explicit serial and QA-only run-as access")
    if not re.fullmatch(r"CUSA[0-9]{5}", args.title_id):
        parser.error("--title-id must be CUSA followed by five digits")
    for path in (args.base, args.update):
        if not (path / "sce_sys" / "param.sfo").is_file():
            parser.error(f"Missing extracted sce_sys/param.sfo in {path}")

    adb = [args.adb, "-s", args.serial]
    package = QA_PACKAGE if args.companion_qa else PACKAGE
    device_files = f"/sdcard/Android/data/{package}/files"
    device_data = f"{device_files}/game"
    identity = [] if args.adb_shell else ["run-as", package]
    shell = [*adb, "shell", "-T", *identity]

    if args.companion_qa:
        # A working run-as is itself an installed/debuggable-package check. Refuse
        # the transfer rather than retrying as shell or touching another package.
        private_root = subprocess.check_output([*shell, "pwd"], text=True).strip()
        if not re.fullmatch(r"/data/(?:user/[0-9]+|data)/" + re.escape(QA_PACKAGE), private_root):
            raise RuntimeError("Could not verify the private Companion QA app sandbox")
        storage = subprocess.check_output([*shell, "readlink", "-f", "/sdcard"], text=True).strip()
        if not re.fullmatch(r"/(?:storage/emulated/[0-9]+|mnt/user/[0-9]+/primary)", storage):
            raise RuntimeError("Unrecognized QA external storage root")
        # Require the directory the QA launcher creates. In particular do not
        # follow an unexpected redirected game root, or create it as another UID.
        verified_data = subprocess.check_output([*shell, "readlink", "-f", device_data],
                                                text=True).strip()
        if verified_data != storage + device_data.removeprefix("/sdcard"):
            raise RuntimeError("Unverified Companion QA game destination")
        subprocess.run([*shell, "test", "-d", device_data], check=True)

    def regular_entry(entry):
        if not (entry.isfile() or entry.isdir()):
            raise ValueError(f"Unexpected entry in game dump: {entry.name}")
        return entry

    def device_sizes(work):
        listing = subprocess.check_output([*shell, "find", work, "-type", "f", "-exec",
                                           "stat", "-c", "'%s %n'", "{}", "+"], text=True)
        sizes = {}
        for line in listing.splitlines():
            size, _, name = line.partition(" ")
            if name.startswith(work + "/"):
                sizes[name[len(work) + 1:]] = int(size)
        return sizes

    def promote(work, target, expected):
        if args.adb_shell:
            subprocess.run([*shell, "chmod", "-R", "g+rX", work], check=True)
        subprocess.run([*shell, "mv", "-nT", work, target], check=True)
        if subprocess.run([*shell, "test", "-e", work], check=False).returncode == 0:
            raise RuntimeError(f"Destination appeared during the transfer: {target}")
        if device_sizes(target) != expected:
            raise RuntimeError(f"Could not verify promoted destination: {target}")

    def stage(source, folder):
        target = f"{device_data}/{folder}"
        if args.companion_qa and subprocess.run([*shell, "test", "-L", target],
                                                check=False).returncode == 0:
            raise RuntimeError("Refusing linked QA destination")
        expected = {item.relative_to(source).as_posix(): item.stat().st_size
                    for item in source.rglob("*") if item.is_file()}
        have_target = subprocess.run([*shell, "test", "-e", target], check=False)
        if have_target.returncode == 0:
            if args.resume and device_sizes(target) == expected:
                print(f"Already staged {folder}", flush=True)
                return
            raise RuntimeError(f"Destination already exists: {target}")
        if args.resume:
            candidates = subprocess.check_output([
                *shell, "find", device_files, "-maxdepth", "1", "-type", "d",
                "-name", f"'.staging-{folder}-??????'"], text=True).splitlines()
            for work in sorted(candidates):
                if not re.fullmatch(re.escape(f"{device_files}/.staging-{folder}-") +
                                    r"[A-Za-z0-9]{6}", work):
                    continue
                if device_sizes(work) == expected:
                    promote(work, target, expected)
                    print(f"Recovered {folder} from {work}", flush=True)
                    return
                print(f"Incomplete staging copy left in {work}", flush=True)
        work = subprocess.check_output([*shell, "mktemp", "-d",
                                        f"{device_files}/.staging-{folder}-XXXXXX"], text=True).strip()
        if args.companion_qa and not re.fullmatch(
                re.escape(f"{device_files}/.staging-{folder}-") + r"[A-Za-z0-9]{6}", work):
            raise RuntimeError("Unverified QA staging directory")
        print(f"Copying {folder} to the device", flush=True)
        if args.adb_shell:
            # The sync service reports completion after the device writes the files.
            for item in source.rglob("*"):
                if item.is_symlink() or not (item.is_file() or item.is_dir()):
                    raise ValueError(f"Unexpected entry in game dump: {item}")
            subprocess.run([*adb, "push", "-q", "-Z",
                            *(str(item) for item in sorted(source.iterdir())), work + "/"],
                           check=True)
        else:
            # ADB's shell mode on Windows truncates binary stdin at Ctrl+Z.
            with subprocess.Popen([*adb, "exec-in", *identity, "tar", "-xf", "-", "-C", work],
                                  stdin=subprocess.PIPE) as extract:
                with tarfile.open(fileobj=extract.stdin, mode="w|", format=tarfile.GNU_FORMAT) as archive:
                    for item in sorted(source.iterdir()):
                        archive.add(item, arcname=item.name, filter=regular_entry)
                extract.stdin.close()
                if extract.wait() != 0:
                    raise RuntimeError(f"Device could not extract {folder}")
        if device_sizes(work) != expected:
            raise RuntimeError(f"Incomplete device copy; inspect {work}")
        promote(work, target, expected)
        print(f"Staged {folder}", flush=True)

    stage(args.update, f"{args.title_id}-patch-1.11")
    stage(args.base, args.title_id)


if __name__ == "__main__":
    main()
