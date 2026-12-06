# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import companion_ffmpeg_cache as cache
from package_game import ELF64_HEADER, ELF64_PROGRAM_HEADER


SCOPE = {"GITHUB_EVENT_NAME": "push", "GITHUB_REF": cache.BRANCH,
         "GITHUB_REPOSITORY": "example/project", "RUNNER_OS": "Linux", "RUNNER_ARCH": "X64",
         "ImageOS": "ubuntu24", "ImageVersion": "fixture-v1", "ANDROID_API": "33"}


def elf(arch=183):
    ident = b"\x7fELF\x02\x01\x01".ljust(16, b"\0")
    hdr_size, phdr_size = ELF64_HEADER.size, ELF64_PROGRAM_HEADER.size
    hdr = ELF64_HEADER.pack(ident, 3, arch, 1, 0, hdr_size, 0, 0,
                            hdr_size, phdr_size, 1, 0, 0, 0)
    return hdr + ELF64_PROGRAM_HEADER.pack(1, 5, 0, 0, 0, len(hdr), len(hdr), 16 * 1024)


def fake_readelf(command, **_kwargs):
    return f" 0x000000000000000e (SONAME) Library soname: [{command[-1].name}]\n"


class CompanionFfmpegCacheTest(unittest.TestCase):
    def setUp(self):
        space = TemporaryDirectory()
        self.addCleanup(space.cleanup)
        self.work = Path(space.name)
        self.install = self.work / "fresh/install"
        self.cache = self.work / "cache"
        self.restored = self.work / "restored/install"
        self.readelf = self.work / "readelf"
        self.key = cache.SCHEMA + "-" + ("a" * 64)
        for folder, primary in cache.HEADERS.items():
            headers = self.install / "include" / folder
            headers.mkdir(parents=True)
            (headers / primary).write_bytes(b"/* FFmpeg fixture */\n")
            (headers / "version_major.h").write_bytes(b"#define VERSION_MAJOR 42\n")
        (self.install / "lib").mkdir()
        for name in cache.FFMPEG_LIBRARIES:
            (self.install / "lib" / name).write_bytes(elf())
        # The real install also has pkg-config and notices, which the game link
        # and packager do not consume from this prefix.
        (self.install / "share").mkdir()
        (self.install / "share" / "unrelated.txt").write_text("not in the cache")
        (self.install / "lib" / "pkgconfig").mkdir()
        (self.install / "lib" / "pkgconfig" / "unused.pc").write_text("not in the cache")

    def pack(self):
        with patch.object(cache.subprocess, "check_output", side_effect=fake_readelf):
            cache.pack(self.install, self.cache, self.key, self.readelf)

    def test_cache_round_trip_has_only_public_headers_and_six_libraries(self):
        self.pack()
        with patch.object(cache.subprocess, "check_output", side_effect=fake_readelf):
            cache.restore(self.cache, self.restored, self.key, self.readelf)
        files = cache.payload(self.install, exact=False)
        self.assertEqual(set(cache.payload(self.restored, exact=False)), set(files))
        self.assertEqual({path.name for path in self.restored.iterdir()}, {"include", "lib"})
        for name, original in files.items():
            self.assertEqual((self.restored / name).read_bytes(), original.read_bytes())

    def test_refuses_stale_or_changed_cache_without_materializing(self):
        self.pack()
        with self.assertRaisesRegex(ValueError, "manifest"):
            cache.restore(self.cache, self.restored, "wrong-key", self.readelf)
        (self.cache / "include/libavcodec/avcodec.h").write_text("modified")
        with self.assertRaisesRegex(ValueError, "manifest"):
            cache.restore(self.cache, self.restored, self.key, self.readelf)
        self.assertFalse(self.restored.exists())

    def test_refuses_wrong_elf_architecture_and_wrong_soname(self):
        offending = self.install / "lib/libavcodec.so"
        offending.write_bytes(elf(arch=62))
        with (patch.object(cache.subprocess, "check_output", side_effect=fake_readelf),
              self.assertRaisesRegex(ValueError, "AArch64")):
            cache.pack(self.install, self.cache, self.key, self.readelf)
        offending.write_bytes(elf())
        with (patch.object(cache.subprocess, "check_output", return_value="(SONAME) [other.so]"),
              self.assertRaisesRegex(ValueError, "SONAME")):
            cache.pack(self.install, self.cache, self.key, self.readelf)
        self.assertFalse(self.cache.exists())

    def test_refuses_unexpected_cache_files_or_manifest_paths(self):
        self.pack()
        extra = self.cache / "lib/unexpected.so"
        extra.write_bytes(elf())
        with self.assertRaisesRegex(ValueError, "unexpected files"):
            cache.restore(self.cache, self.restored, self.key, self.readelf)
        extra.unlink()
        path = self.cache / "manifest.json"
        manifest = json.loads(path.read_bytes())
        manifest["files"]["../../unrelated.bin"] = "0" * 64
        path.write_bytes(cache.canonical(manifest))
        with self.assertRaisesRegex(ValueError, "manifest"):
            cache.restore(self.cache, self.restored, self.key, self.readelf)
        self.assertFalse(self.restored.exists())

    def test_does_not_replace_an_existing_install(self):
        self.pack()
        self.restored.mkdir(parents=True)
        sentinel = self.restored / "keep.txt"
        sentinel.write_text("existing")
        with (patch.object(cache.subprocess, "check_output", side_effect=fake_readelf),
              self.assertRaisesRegex(ValueError, "already exists")):
            cache.restore(self.cache, self.restored, self.key, self.readelf)
        self.assertEqual(sentinel.read_text(), "existing")

    def test_refuses_a_symlink_in_the_cache(self):
        self.pack()
        header = self.cache / "include/libavcodec/avcodec.h"
        header.unlink()
        try:
            header.symlink_to(self.install / "include/libavcodec/avcodec.h")
        except OSError as error:
            self.skipTest(str(error))
        with self.assertRaisesRegex(ValueError, "regular file"):
            cache.restore(self.cache, self.restored, self.key, self.readelf)
        self.assertFalse(self.restored.exists())

    def test_scope_excludes_other_branches_and_events(self):
        cache.require_scope(SCOPE)
        for change in ({"GITHUB_EVENT_NAME": "pull_request"}, {"GITHUB_EVENT_NAME": "workflow_dispatch"},
                       {"GITHUB_REF": "refs/heads/main"}, {"RUNNER_OS": "Windows"},
                       {"ImageVersion": ""}, {"ANDROID_API": "34"}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                cache.require_scope(SCOPE | change)

    def test_key_changes_for_tool_recipe_and_runner_identity(self):
        ndk, tools = self.work / "ndk", self.work / "ndk/tools"
        tools.mkdir(parents=True)
        (ndk / "source.properties").write_text("Pkg.Revision = " + cache.NDK_REVISION + "\n")
        host = self.work / "host-tool"
        host.write_bytes(b"host")
        for tool in ("aarch64-linux-android33-clang", "aarch64-linux-android33-clang++",
                     "clang", "clang++", "llvm-ar", "llvm-nm", "llvm-ranlib", "llvm-strip",
                     "llvm-readelf"):
            (tools / tool).write_bytes(tool.encode())
        for relative in cache.IDENTITY_PATHS:
            path = self.work / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b"recipe")
        with patch.object(cache.shutil, "which", return_value=str(host)):
            def key(env=SCOPE):
                return cache.cache_key(self.work, ndk, tools, env)
            original = key()
            self.assertEqual(original, key())
            self.assertNotEqual(original, key(SCOPE | {"ImageVersion": "new-image"}))
            self.assertNotEqual(original, key(SCOPE | {"GITHUB_REPOSITORY": "another/project"}))
            with self.assertRaisesRegex(ValueError, "ambient"):
                key(SCOPE | {"CFLAGS": "-g"})
            (self.work / cache.PATCH).write_bytes(b"different patch")
            patched = key()
            self.assertNotEqual(original, patched)
            (tools / "clang").write_bytes(b"new compiler")
            self.assertNotEqual(patched, key())
            (ndk / "source.properties").write_text("Pkg.Revision = 29.0.0")
            with self.assertRaisesRegex(ValueError, "NDK"):
                key()

    def test_ffmpeg_source_is_clean_or_exactly_patched(self):
        source = self.work / "source"
        source.mkdir()

        def git(*args):
            return subprocess.check_output(
                ("git", "-C", source, "-c", "core.autocrlf=false",
                 "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                 "-c", "commit.gpgsign=false", *args))

        git("init", "-q")
        patch_file = self.work / "change.patch"
        changes = []
        for name in cache.PATCH_FILES:
            path = source / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b"original\n")
            changes.append(f"--- a/{name}\n+++ b/{name}\n@@ -1 +1 @@\n-original\n+changed\n")
        patch_file.write_bytes("".join(changes).encode())
        git("add", ".")
        git("commit", "-qm", "fixture")
        revision = git("rev-parse", "HEAD").decode().strip()
        with self.assertRaisesRegex(ValueError, "pinned commit"):
            cache.verify_source(source, patch_file, patched=False)
        with patch.object(cache, "REVISION", revision):
            cache.verify_source(source, patch_file, patched=False)
            git("apply", patch_file)
            cache.verify_source(source, patch_file, patched=True)
            with self.assertRaisesRegex(ValueError, "unexpected changes"):
                cache.verify_source(source, patch_file, patched=False)
            (source / cache.PATCH_FILES[0]).write_bytes(b"changed\nextra edit\n")
            with self.assertRaisesRegex(ValueError, "exactly match"):
                cache.verify_source(source, patch_file, patched=True)


if __name__ == "__main__":
    unittest.main()
