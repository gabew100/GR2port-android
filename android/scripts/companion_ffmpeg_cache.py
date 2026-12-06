#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Prepare and validate a thin FFmpeg cache for trusted Companion QA pushes.

No cache transport occurs here. The manifest detects mismatches and corruption,
not a hostile writer who can replace both it and the payload. Use only an exact
key from a trusted producer on the Companion branch, never PR or release jobs.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import tempfile

from package_game import FFMPEG_LIBRARIES, verify_native_library


REVISION = "3a0867c2bfda4a4d4309ca1a8cbdc6175e67f587"
NDK_REVISION = "30.0.16248370"
BRANCH = "refs/heads/android/companion-iteration"
SCHEMA = "gr2-companion-ffmpeg-v1"
PATCH = Path("android/patches/ffmpeg-aac-consumed-bytes.patch")
RECIPE = Path("android/scripts/build-ffmpeg.sh")
IDENTITY_PATHS = (PATCH, RECIPE, Path("android/scripts/package_game.py"),
                  Path("android/scripts/companion_ffmpeg_cache.py"))
PATCH_FILES = ("libavcodec/aac/aacdec.c", "libavcodec/aac/aacdec.h")
HEADERS = {Path(name).stem: Path(name).stem.removeprefix("lib") + ".h"
           for name in FFMPEG_LIBRARIES}
HEADER_NAME = re.compile(r"[A-Za-z0-9_]+\.h")
SONAME = re.compile(r"\(SONAME\)[^\n]*\[([^\]\n]+)\]")
BUILD_FLAGS = ("CFLAGS", "CPPFLAGS", "CXXFLAGS", "LDFLAGS", "ASFLAGS",
               "PKG_CONFIG", "PKG_CONFIG_PATH", "PKG_CONFIG_LIBDIR",
               "SOURCE_DATE_EPOCH", "CPATH", "C_INCLUDE_PATH", "CPLUS_INCLUDE_PATH")


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for data in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(data)
    return h.hexdigest()


def canonical(value):
    return (json.dumps(value, sort_keys=True, separators=(",", ":")) + "\n").encode()


def require_scope(env):
    if (env.get("GITHUB_EVENT_NAME") != "push" or env.get("GITHUB_REF") != BRANCH
            or env.get("RUNNER_OS") != "Linux" or env.get("RUNNER_ARCH") != "X64"
            or not env.get("ImageOS") or not env.get("ImageVersion")
            or env.get("ANDROID_API") != "33"
            or not re.fullmatch(r"[\w.-]+/[\w.-]+", env.get("GITHUB_REPOSITORY", ""))):
        raise ValueError("expected an Ubuntu 24.04 x64 Companion push targeting Android API 33")


def verify_source(source, patch, patched):
    def git(*args):
        return subprocess.check_output(("git", "-C", source, *args))

    if git("rev-parse", "HEAD").decode().strip() != REVISION:
        raise ValueError("FFmpeg checkout is not at the pinned commit")
    expected = {f" M {name}".encode() for name in PATCH_FILES} if patched else set()
    status = git("status", "--porcelain=v1", "-z", "--untracked-files=all", "--ignored=matching")
    if set(status.rstrip(b"\0").split(b"\0")) - {b""} != expected:
        raise ValueError("FFmpeg checkout contains unexpected changes")
    if not patched:
        return
    # Apply to pristine pinned blobs, not the existing source tree. This checks
    # even additional edits to the two files modified by the real build patch.
    with tempfile.TemporaryDirectory() as stage:
        base = Path(stage)
        for name in PATCH_FILES:
            file = base / name
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes(git("show", f"HEAD:{name}"))
        subprocess.run(("git", "-c", "core.autocrlf=false", "apply", "--no-index", patch),
                       cwd=base, check=True,
                       env=os.environ | {"GIT_CEILING_DIRECTORIES": str(base.parent)})
        for name in PATCH_FILES:
            if (base / name).read_bytes() != (source / name).read_bytes():
                raise ValueError("FFmpeg changes do not exactly match the pinned build patch")


def cache_key(repo, ndk, tools, env):
    info = (ndk / "source.properties").read_text(encoding="utf-8")
    revisions = re.findall(r"^Pkg\.Revision\s*=\s*([^\s]+)\s*$", info, flags=re.M)
    if revisions != [NDK_REVISION]:
        raise ValueError("incorrect NDK revision for Companion FFmpeg")
    if any(env.get(flag) for flag in BUILD_FLAGS):
        raise ValueError("unexpected ambient FFmpeg build flags")
    commands = {}
    fingerprints = {}

    def tool_digest(path):
        binary = path.resolve(strict=True)
        if binary not in fingerprints:
            fingerprints[binary] = digest(binary)
        return fingerprints[binary]

    for name in ("bash", "make", "pkg-config"):
        path = shutil.which(name)
        if not path:
            raise ValueError(f"missing build tool: {name}")
        commands[name] = tool_digest(Path(path))
    for name in ("aarch64-linux-android33-clang", "aarch64-linux-android33-clang++",
                 "clang", "clang++", "llvm-ar", "llvm-nm", "llvm-ranlib", "llvm-strip",
                 "llvm-readelf"):
        commands[name] = tool_digest(tools / name)
    material = {
        "schema": SCHEMA, "repository": env["GITHUB_REPOSITORY"], "branch": BRANCH,
        "image": (env["ImageOS"], env["ImageVersion"]), "abi": "arm64-v8a",
        "api": env["ANDROID_API"], "ffmpeg": REVISION, "ndk": NDK_REVISION,
        # FFmpeg embeds configure arguments including the absolute install/toolchain paths.
        "workspace": str(repo), "ndk_root": str(ndk), "tools": commands,
        "files": {path.as_posix(): digest(repo / path) for path in IDENTITY_PATHS},
    }
    return SCHEMA + "-" + hashlib.sha256(canonical(material)).hexdigest()


def regular(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"expected a nonempty, regular file: {path}")
    return path


def names(path):
    if path.is_symlink() or not path.is_dir():
        raise ValueError(f"expected a regular directory: {path}")
    return {entry.name for entry in path.iterdir()}


def payload(prefix, exact):
    top = names(prefix)
    if exact and top != {"include", "lib", "manifest.json"}:
        raise ValueError("unexpected cache directory layout")
    include = prefix / "include"
    if names(include) != HEADERS.keys():
        raise ValueError("unexpected FFmpeg include directories")
    lib = prefix / "lib"
    libraries = names(lib)
    if exact and libraries != set(FFMPEG_LIBRARIES):
        raise ValueError("unexpected files in cached FFmpeg library directory")
    files = {}
    for folder, primary in HEADERS.items():
        group = include / folder
        entries = names(group)
        if primary not in entries or any(not HEADER_NAME.fullmatch(name) for name in entries):
            raise ValueError(f"incomplete or unexpected FFmpeg headers in {group}")
        for name in entries:
            files[f"include/{folder}/{name}"] = regular(group / name)
    for name in FFMPEG_LIBRARIES:
        files[f"lib/{name}"] = regular(lib / name)
    return files


def verify_libraries(files, readelf):
    for name in FFMPEG_LIBRARIES:
        path = files[f"lib/{name}"]
        verify_native_library(path)
        dynamic = subprocess.check_output((readelf, "-d", path), text=True,
                                          env=os.environ | {"LC_ALL": "C"})
        if SONAME.findall(dynamic) != [name]:
            raise ValueError(f"unexpected SONAME for {name}")


def materialize(files, destination, manifest=None):
    if destination.exists() or destination.is_symlink():
        raise ValueError(f"destination already exists: {destination}")
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as outer:
        work = Path(outer) / "payload"
        for name, source in sorted(files.items()):
            target = work / name
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source, target)
        if manifest is not None:
            (work / "manifest.json").write_bytes(canonical(manifest))
        work.rename(destination)


def pack(install, cache, key, readelf):
    files = payload(install, exact=False)
    verify_libraries(files, readelf)
    manifest = {"key": key, "files": {name: digest(path) for name, path in files.items()}}
    materialize(files, cache, manifest)


def restore(cache, install, key, readelf):
    files = payload(cache, exact=True)
    manifest = json.loads(regular(cache / "manifest.json").read_bytes())
    expected = {"key": key, "files": {name: digest(path) for name, path in files.items()}}
    if manifest != expected:
        raise ValueError("FFmpeg cache manifest does not match the exact key and files")
    verify_libraries(files, readelf)
    materialize(files, install)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("key", "pack", "restore"))
    parser.add_argument("--ndk", required=True, type=Path)
    args = parser.parse_args()
    try:
        require_scope(os.environ)
        if platform.system() != "Linux" or platform.machine() != "x86_64":
            raise ValueError("expected the Linux x64 runner")
        os_release = platform.freedesktop_os_release()
        if (os_release.get("ID"), os_release.get("VERSION_ID")) != ("ubuntu", "24.04"):
            raise ValueError("expected the Ubuntu 24.04 runner")
        repo = Path(__file__).resolve().parents[2]
        ndk = args.ndk.resolve(strict=True)
        tools = ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin"
        out = repo / "out"
        source = out / "ffmpeg-source"
        install = out / "android-ffmpeg/install"
        cache = out / "companion-ffmpeg-cache"
        verify_source(source, repo / PATCH, patched=args.action == "pack")
        key = cache_key(repo, ndk, tools, os.environ)
        if args.action == "key":
            print(key)
        elif args.action == "pack":
            pack(install, cache, key, tools / "llvm-readelf")
        else:
            restore(cache, install, key, tools / "llvm-readelf")
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        parser.exit(1, f"Companion FFmpeg cache: {error}\n")


if __name__ == "__main__":
    main()
