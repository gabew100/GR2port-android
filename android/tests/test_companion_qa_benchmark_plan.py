# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

from contextlib import redirect_stderr, redirect_stdout
import csv
import hashlib
import importlib.util
import io
import json
from pathlib import Path
from types import SimpleNamespace
import stat
import tempfile
import unittest
from unittest.mock import patch
import zipfile


ANDROID = Path(__file__).resolve().parents[1]
SCRIPT = ANDROID / "scripts" / "companion_qa_benchmark_plan.py"
SPEC = importlib.util.spec_from_file_location("qa_benchmark_plan", SCRIPT)
planner = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(planner)


class CompanionQaBenchmarkPlanTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.copy = self.root / "local-disposable-copy.zip"
        # The plan must attest only the digest, never inspect or print this archive's members.
        with zipfile.ZipFile(self.copy, "w") as z:
            z.writestr("DO_NOT_READ_MEMBER.bin", b"SYNTHETIC SAVE BODY")
        self.fixture_sha = hashlib.sha256(self.copy.read_bytes()).hexdigest()
        self.route = self.root / "one-checkpoint.json"
        self.set_route()

    def set_route(self, steps=None, **extra):
        if steps is None:
            steps = [{"action": "look-left", "hold": 0.35}, {"wait": 2}]
        self.route.write_text(json.dumps({
            "expected_checkpoints": ["episode-04"],
            "scenarios": [{"id": "episode-04", "route": steps, "warmup": 8,
                           "seed_setup": [{"action": "DO_NOT_EXECUTE_LEGACY_SETUP"}], **extra}],
        }), encoding="ascii")

    def options(self):
        return [
            "--dry-run", "--serial", "192.0.2.2:10400", "--apk-sha256", "a" * 64,
            "--fixture-id", "copied-episode-04", "--title-id", "CUSA03694",
            "--copied-fixture-zip", str(self.copy), "--fixture-sha256", self.fixture_sha,
            "--confirm-disposable-fixture", "--route", str(self.route), "--checkpoint", "episode-04",
        ]

    def call(self, args, success=True, parse=json.loads):
        out = io.StringIO()
        err = io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            # No device transport, external process, shell command or archive entry reader is needed.
            with patch("subprocess.Popen", side_effect=AssertionError("unexpected subprocess")), \
                    patch("os.system", side_effect=AssertionError("unexpected shell")), \
                    patch("zipfile.ZipFile.open", side_effect=AssertionError("unexpected archive entry read")):
                if success:
                    planner.main(args)
                else:
                    with self.assertRaises(SystemExit) as exc:
                        planner.main(args)
                    self.assertEqual(2, exc.exception.code)
                    self.assertFalse(out.getvalue())
        return parse(out.getvalue()) if success else err.getvalue()

    def replace(self, option, value):
        args = self.options()
        args[args.index(option) + 1] = value
        return args

    def test_safe_scoped_plan_neither_mutates_files_nor_claims_physical_evidence(self):
        before = {p.name: p.read_bytes() for p in self.root.iterdir()}
        plan = self.call(self.options())
        self.assertEqual(before, {p.name: p.read_bytes() for p in self.root.iterdir()})
        self.assertTrue(plan["dry_run"])
        self.assertEqual("planned_not_run", plan["status"])
        self.assertEqual({"package": planner.PACKAGE, "expected_apk_sha256": "a" * 64, "verified": False},
                         plan["app"])
        self.assertFalse(plan["device"]["verified"])
        self.assertFalse(plan["fixture"]["qa_import_and_checkpoint_verified"])
        self.assertFalse(plan["fixture"]["archive_contents_or_provenance_verified"])
        self.assertTrue(plan["fixture"]["copy_attested_by_operator"])
        self.assertEqual(self.fixture_sha, plan["fixture"]["copied_zip_sha256"])
        self.assertEqual(["companion_off", "world_idle", "world_active", "district_follow", "camera_active"],
                         [m["id"] for m in plan["modes"]])
        self.assertEqual("camera_guest_only", plan["extra_control"]["id"])
        self.assertEqual(plan["comparison_order"]["non_camera"][0][::-1],
                         plan["comparison_order"]["non_camera"][1])
        rendered = json.dumps(plan)
        for text in ("DO_NOT_READ_MEMBER", "SYNTHETIC SAVE BODY", "DO_NOT_EXECUTE_LEGACY_SETUP",
                     self.copy.name, self.route.name, "sendevent", "logcat -c"):
            self.assertNotIn(text, rendered)

    def test_checked_in_episode_04_route_can_be_planned_without_using_its_seed_setup(self):
        route = ANDROID / "benchmarks" / "thor-episode-04.json"
        plan = self.call(self.replace("--route", str(route)))
        self.assertEqual("episode-04", plan["route"]["checkpoint"])
        self.assertEqual("look-left", plan["route"]["upper_screen_steps"][0]["action"])
        self.assertNotIn("seed_setup", plan["route"])

    def test_run_sheet_has_unique_labels_and_keeps_camera_controls_paired(self):
        plan = self.call(self.options() + ["--window-seconds", "30"])
        runs = plan["run_sheet"]
        self.assertEqual(12, len(runs))
        self.assertEqual(360, plan["planned_recording_seconds_excluding_warmup"])
        self.assertEqual(12, len({run["label"] for run in runs}))
        self.assertEqual(["camera_guest_only", "camera_active", "camera_active", "camera_guest_only"],
                         [run["mode"] for run in runs[-4:]])
        for comparison, passes in plan["comparison_order"].items():
            for index, mode_ids in enumerate(passes, 1):
                self.assertEqual(mode_ids, [run["mode"] for run in runs
                                           if run["comparison"] == comparison and run["pass"] == index])
        labels = " ".join(run["label"] for run in runs)
        self.assertNotIn(plan["device"]["serial"], labels)
        self.assertNotIn(plan["fixture"]["id"], labels)

    def test_window_timing_excludes_warmup_and_preserves_route_identity(self):
        plan = self.call(self.options())
        shorter = self.call(self.options() + ["--window-seconds", "20"])
        self.assertEqual(8, plan["route"]["warmup_seconds"])
        self.assertAlmostEqual(2.35, plan["route"]["planned_step_seconds"])
        self.assertAlmostEqual(57.65, plan["route"]["planned_neutral_tail_seconds"])
        self.assertAlmostEqual(17.65, shorter["route"]["planned_neutral_tail_seconds"])
        self.assertEqual(plan["route"]["sha256"], shorter["route"]["sha256"])
        self.assertIn("Begin capture after warm-up", " ".join(plan["future_run_requirements"]))

    def test_blank_worksheet_matches_plan_without_exporting_private_fields(self):
        args = self.options() + ["--window-seconds", "30"]
        plan = self.call(args)
        raw = self.call(args + ["--format", "worksheet-csv"], parse=str)
        rows = list(csv.DictReader(io.StringIO(raw)))
        self.assertEqual(len(plan["run_sheet"]), len(rows))
        fields = ("observed_window_seconds", "mode_confirmed", "starting_temperature_c",
                  "game_fps", "game_frame_gap_p95_ms", "preview_updates_per_second")
        for run, row in zip(plan["run_sheet"], rows):
            self.assertEqual({"run_label": run["label"], "comparison": run["comparison"],
                              "pass": str(run["pass"]), "mode": run["mode"],
                              "planned_window_seconds": "30", **dict.fromkeys(fields, "")}, row)
        for value in (plan["device"]["serial"], plan["app"]["expected_apk_sha256"],
                      plan["fixture"]["id"], plan["fixture"]["title_id"], self.fixture_sha,
                      plan["route"]["sha256"], self.copy.name, self.route.name, "look-left"):
            self.assertNotIn(value, raw)

    def test_worksheet_still_requires_matching_fixture(self):
        args = self.replace("--fixture-sha256", "b" * 64) + ["--format", "worksheet-csv"]
        self.assertIn("SHA-256 mismatch", self.call(args, success=False))

    def test_decimal_steps_can_fill_a_window_exactly_but_not_exceed_it(self):
        self.set_route([{"action": "look-left", "hold": 0.2}] * 100)
        args = self.options() + ["--window-seconds", "20"]
        full = self.call(args)
        self.assertEqual(20, full["route"]["planned_step_seconds"])
        self.assertEqual(0, full["route"]["planned_neutral_tail_seconds"])
        self.set_route([{"action": "look-left", "hold": 0.2}] * 100 + [{"wait": 0.01}])
        self.assertIn("does not fit", self.call(args, success=False))

    def test_dry_run_disposable_attestation_and_qa_package_are_not_overridable(self):
        for flag in ("--dry-run", "--confirm-disposable-fixture"):
            args = self.options()
            args.remove(flag)
            self.assertIn(flag, self.call(args, success=False))
        args = self.options() + ["--package", "org.gr2port.android"]
        self.assertIn("unrecognized arguments", self.call(args, success=False))

    def test_reject_ambiguous_identity_and_mismatched_fixture_without_disclosing_path(self):
        cases = [
            ("--serial", "auto"), ("--serial", "192.0.2.*"), ("--serial", " "), ("--serial", "A\nB"),
            ("--apk-sha256", "a" * 63), ("--fixture-sha256", "b" * 64),
            ("--checkpoint", "episode-99"), ("--title-id", "CUSA../"),
            ("--copied-fixture-zip", str(self.root / "not-present-secret-fixture.zip")),
        ]
        for key, bad in cases:
            with self.subTest(key=key, bad=bad):
                error = self.call(self.replace(key, bad), success=False)
                self.assertNotIn(str(self.root), error)
                self.assertNotIn("not-present-secret-fixture.zip", error)

    def test_linked_fixture_is_rejected_before_opening(self):
        original_lstat = Path.lstat
        copy = self.copy

        def simulated_link(path):
            if path == copy:
                return SimpleNamespace(st_mode=stat.S_IFLNK, st_size=100)
            return original_lstat(path)

        with patch.object(Path, "lstat", simulated_link):
            self.assertIn("not a link", self.call(self.options(), success=False))

    def test_refuse_noisy_or_uncertain_routes(self):
        for steps in [[{"action": "start"}], [{"wait": True}], [{"wait": float("nan")}],
                      [{"wait": 75}], [{"action": "look-left", "command": "shell"}]]:
            with self.subTest(steps=steps):
                self.set_route(steps)
                self.assertIn("Could not plan", self.call(self.options(), success=False))
        self.set_route(workload="presentation")
        self.assertIn("active gameplay", self.call(self.options(), success=False))
        for raw in ['{"scenario_files":["separate.json"]}',
                    '{"expected_checkpoints":["episode-04"],"scenarios":[], "scenarios": []}']:
            self.route.write_text(raw, encoding="ascii")
            self.assertIn("Could not plan", self.call(self.options(), success=False))


if __name__ == "__main__":
    unittest.main()
