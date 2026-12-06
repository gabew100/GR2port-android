# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import contextlib
import io
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import stage_game as stage


class Device:
    """In-memory command recorder; no ADB process, device, or real dump."""
    def __init__(self, installed=True, redirected=False, foreign_temp=False):
        self.installed = installed
        self.redirected = redirected
        self.foreign_temp = foreign_temp
        self.commands = []
        self.dirs = set()
        self.prefix = ["adb", "-s", "fake-thor"]
        self.files = "/sdcard/Android/data/" + stage.QA_PACKAGE + "/files"
        self.root = self.files + "/game"

    def command(self, args, binary=False):
        self.commands.append(args)
        prefix = self.prefix + (["exec-in"] if binary else ["shell", "-T"])
        prefix += ["run-as", stage.QA_PACKAGE]
        assert args[:len(prefix)] == prefix, args
        for part in args:
            if "/Android/data/" in part:
                assert part == self.files or part.startswith(self.files + "/"), part
        return args[len(prefix):]

    def output(self, args, **kwargs):
        command = self.command(args)
        if command == ["pwd"]:
            if not self.installed:
                raise subprocess.CalledProcessError(1, args)
            return "/data/user/0/" + stage.QA_PACKAGE
        if command == ["readlink", "-f", "/sdcard"]:
            return "/storage/emulated/0"
        if command == ["readlink", "-f", self.root]:
            return ("/wrong" if self.redirected else "/storage/emulated/0") + self.root[7:]
        if command[:2] == ["mktemp", "-d"]:
            temp = "/outside/foo" if self.foreign_temp else command[2][:-6] + "A12345"
            self.dirs.add(temp)
            return temp
        if command[0] == "find" and command[2:4] == ["-type", "f"]:
            assert command[1] in self.dirs
            return "3 " + command[1] + "/sce_sys/param.sfo\n"
        raise AssertionError(command)

    def run(self, args, check):
        command = self.command(args)
        if command == ["test", "-d", self.root]:
            code = 0
        elif command[:2] == ["test", "-L"]:
            code = 1
        elif command[:2] == ["test", "-e"]:
            code = 0 if command[2] in self.dirs else 1
        elif command[:2] == ["mv", "-nT"]:
            assert command[2] in self.dirs and command[3] not in self.dirs
            self.dirs.remove(command[2])
            self.dirs.add(command[3])
            code = 0
        else:
            raise AssertionError(command)
        if check and code:
            raise subprocess.CalledProcessError(code, args)
        return subprocess.CompletedProcess(args, code)

    def popen(self, args, stdin):
        command = self.command(args, binary=True)
        assert command[:4] == ["tar", "-xf", "-", "-C"] and command[4] in self.dirs
        class Process(contextlib.AbstractContextManager):
            def __init__(self):
                self.stdin = io.BytesIO()

            def __exit__(self, *exc):
                self.stdin.close()

            def wait(self):
                return 0
        return Process()


class CompanionQaStageTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        fixture = Path(self.tmp.name) / "synthetic"
        (fixture / "sce_sys").mkdir(parents=True)
        (fixture / "sce_sys" / "param.sfo").write_bytes(b"abc")
        self.args = ["--companion-qa", "--serial", "fake-thor", "--title-id", "CUSA00001",
                     "--base", str(fixture), "--update", str(fixture)]

    def invoke(self, device):
        with (patch.object(stage.subprocess, "check_output", side_effect=device.output),
              patch.object(stage.subprocess, "run", side_effect=device.run),
              patch.object(stage.subprocess, "Popen", side_effect=device.popen),
              contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO())):
            stage.main(self.args)

    def test_stages_both_trees_only_as_qa_and_resumes_without_writes(self):
        device = Device()
        self.invoke(device)
        self.assertEqual(device.dirs, {device.root + "/" + folder for folder in
                                      ("CUSA00001", "CUSA00001-patch-1.11")})
        self.assertEqual(sum("exec-in" in cmd for cmd in device.commands), 2)
        device.commands.clear()
        self.args.append("--resume")
        self.invoke(device)
        self.assertFalse(any(t in cmd for cmd in device.commands for t in ("exec-in", "mktemp", "mv")))

    def test_missing_install_or_redirected_root_stops_before_copy(self):
        for device in (Device(installed=False), Device(redirected=True)):
            with self.subTest(device=device), self.assertRaises((RuntimeError,
                                                                subprocess.CalledProcessError)):
                self.invoke(device)
            self.assertFalse(any(t in cmd for cmd in device.commands for t in ("exec-in", "mktemp", "mv")))

    def test_untrusted_staging_path_never_receives_an_archive(self):
        device = Device(foreign_temp=True)
        with self.assertRaisesRegex(RuntimeError, "staging directory"):
            self.invoke(device)
        self.assertFalse(any("exec-in" in cmd or "mv" in cmd for cmd in device.commands))

    def test_no_fallback_or_implicit_device(self):
        for bad in (self.args + ["--adb-shell"], [a if a != "fake-thor" else " " for a in self.args],
                    self.args[:1] + self.args[3:]):
            with self.subTest(bad=bad):
                device = Device()
                with patch.object(self, "args", bad), self.assertRaises(SystemExit):
                    self.invoke(device)
                self.assertEqual(device.commands, [])


if __name__ == "__main__":
    unittest.main()
