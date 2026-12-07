#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Print a host-only dry-run plan for an isolated Companion QA comparison."""

import argparse
import csv
import hashlib
import json
import math
import os
from pathlib import Path
import re
import stat
import sys


PACKAGE = "org.gr2port.android.companionqa"
RELEASE = "1.11"
ZIP_LIMIT = 258 << 20  # Bound the same archive input class as the launcher's Save Data import.
ROUTE_LIMIT = 128 << 10
SERIAL = re.compile(r"(?:[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}|\[[0-9A-Fa-f:]{2,64}\]:[0-9]{1,5})")
LABEL = re.compile(r"[a-z0-9][a-z0-9_-]{0,63}")
SHA256 = re.compile(r"[0-9a-f]{64}")
TITLE = re.compile(r"CUSA[0-9]{5}")
# Only ordinary upper-screen movement. Never interpret a launcher/save/menu sequence.
MOVEMENT = {
    "move-left", "move-right", "move-up", "move-down",
    "look-left", "look-right", "look-up", "look-down",
}
MODES = (
    ("companion_off", "Companion disabled", "Guest Camera closed; no lower-screen input."),
    ("world_idle", "World map idle", "World visible and settled; do not touch the lower screen."),
    ("world_active", "World map active", "Repeat a recorded lower-screen pan/zoom pattern; do not select a district."),
    ("district_follow", "District following Kat", "Verify the live Following indicator; do not pan the lower map."),
    ("camera_active", "Companion Camera active", "Guest Camera open and live previews observed; do not take a photo."),
)
CAMERA_CONTROL = (
    "camera_guest_only", "Guest Camera only", "Guest Camera open in the same framing, Companion disabled.",
)


def exact(label, value, pattern):
    if not pattern.fullmatch(value):
        raise ValueError(f"invalid {label}")
    return value


def identity(info):
    return info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns


def regular_info(path, cap):
    info = path.lstat()
    reparse_point = getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 0)
    if (not stat.S_ISREG(info.st_mode) or getattr(info, "st_file_attributes", 0) & reparse_point
            or not 0 < info.st_size <= cap):
        raise ValueError("input must be a bounded regular file, not a link")
    return info


def copied_zip_hash(path, expected):
    if path.suffix.lower() != ".zip":
        raise ValueError("copied fixture must be saved as a ZIP")
    before = regular_info(path, ZIP_LIMIT)
    sha256 = hashlib.sha256()
    with path.open("rb") as stream:
        if identity(os.fstat(stream.fileno())) != identity(before):
            raise ValueError("expected a stable copied fixture ZIP")
        remaining = before.st_size
        while remaining:
            part = stream.read(min(1 << 20, remaining))
            if not part:
                raise ValueError("copied fixture changed while being read")
            sha256.update(part)
            remaining -= len(part)
        if stream.read(1) or identity(os.fstat(stream.fileno())) != identity(before):
            raise ValueError("copied fixture changed while being read")
    if identity(regular_info(path, ZIP_LIMIT)) != identity(before):
        raise ValueError("copied fixture changed while being read")
    if sha256.hexdigest() != expected:
        raise ValueError("copied fixture SHA-256 mismatch")
    return expected


def unique_json(pairs):
    result = dict(pairs)
    if len(result) != len(pairs):
        raise ValueError("route contains duplicate JSON keys")
    return result


def bounded_number(value, lo, hi):
    return type(value) in (int, float) and lo <= value <= hi and math.isfinite(value)


def checked_route(path, checkpoint, window):
    before = regular_info(path, ROUTE_LIMIT)
    with path.open("rb") as stream:
        data = stream.read(ROUTE_LIMIT + 1)
        if (len(data) != before.st_size or identity(os.fstat(stream.fileno())) != identity(before)
                or identity(regular_info(path, ROUTE_LIMIT)) != identity(before)):
            raise ValueError("route changed while being read")
    manifest = json.loads(data, object_pairs_hook=unique_json)
    if not isinstance(manifest, dict) or set(manifest) != {"expected_checkpoints", "scenarios"}:
        raise ValueError("use a standalone checkpoint route, without includes")
    entries, known = manifest["scenarios"], manifest["expected_checkpoints"]
    if (not isinstance(entries, list) or not 1 <= len(entries) <= 32
            or not isinstance(known, list) or not 1 <= len(known) <= 32
            or any(not isinstance(x, str) or not LABEL.fullmatch(x) for x in known)
            or len(set(known)) != len(known)
            or any(not isinstance(s, dict) or not isinstance(s.get("id"), str) for s in entries)):
        raise ValueError("invalid checkpoint list")
    found = [s for s in entries if s["id"] == checkpoint]
    ids = [s["id"] for s in entries]
    if len(found) != 1 or set(ids) != set(known) or len(set(ids)) != len(ids):
        raise ValueError("checkpoint is missing or ambiguous in this standalone route")
    entry = found[0]
    if entry.get("workload", "gameplay") != "gameplay":
        raise ValueError("the Companion comparison needs an active gameplay checkpoint")
    steps = entry.get("route")
    if not isinstance(steps, list) or not 1 <= len(steps) <= 200:
        raise ValueError("expected a bounded upper-screen movement route")
    step_seconds = []
    for step in steps:
        if not isinstance(step, dict):
            raise ValueError("invalid route step")
        if set(step) == {"wait"} and bounded_number(step["wait"], 0, 180):
            step_seconds.append(step["wait"])
        elif (set(step) in ({"action"}, {"action", "hold"})
              and isinstance(step["action"], str) and step["action"] in MOVEMENT
              and bounded_number(step.get("hold", 0.2), 0.05, 10)):
            step_seconds.append(step.get("hold", 0.2))
        else:
            raise ValueError("route may only contain bounded movement, camera-look, and wait steps")
    duration = math.fsum(step_seconds)
    warmup = entry.get("warmup", 8)
    if not bounded_number(warmup, 0, 300) or duration > window:
        raise ValueError("warm-up is invalid or the movement route does not fit the capture window")
    route = {"checkpoint": checkpoint, "upper_screen_steps": steps, "warmup_seconds": warmup}
    encoded = json.dumps(route, sort_keys=True, separators=(",", ":")).encode("ascii")
    return {**route, "sha256": hashlib.sha256(encoded).hexdigest(),
            "planned_step_seconds": duration, "planned_neutral_tail_seconds": window - duration,
            "scope": "Operator reference only. No launcher, seed, save, or setup steps are executed."}


def build_plan(args):
    if not args.dry_run or not args.confirm_disposable_fixture:
        raise ValueError("dry-run and disposable fixture attestation are required")
    serial = exact("explicit device serial", args.serial, SERIAL)
    if serial.lower() in {"adb", "all", "any", "auto", "default", "none", "serial"}:
        raise ValueError("supply a literal device serial, not a preset selector")
    apk = exact("APK SHA-256 (64 lowercase hex digits)", args.apk_sha256, SHA256)
    title = exact("title ID", args.title_id, TITLE)
    fixture = exact("fixture ID", args.fixture_id, LABEL)
    digest = exact("fixture SHA-256 (64 lowercase hex digits)", args.fixture_sha256, SHA256)
    checkpoint = exact("checkpoint", args.checkpoint, LABEL)
    route = checked_route(args.route, checkpoint, args.window_seconds)
    copied_zip_hash(args.copied_fixture_zip, digest)
    def mode(entry):
        return dict(zip(("id", "label", "operator_condition"), entry))
    normal_ids = [row[0] for row in MODES[:4]]
    camera_ids = [CAMERA_CONTROL[0], MODES[-1][0]]
    comparison_order = {
        "non_camera": [normal_ids, normal_ids[::-1]],
        "matched_guest_camera": [camera_ids, camera_ids[::-1]],
    }
    # These labels contain no device or fixture identity and cannot be executed.
    run_sheet = []
    for comparison, passes in comparison_order.items():
        for pass_index, ids in enumerate(passes, 1):
            for mode_id in ids:
                run_sheet.append({
                    "label": f"{comparison}-{pass_index}-{mode_id}",
                    "comparison": comparison,
                    "pass": pass_index,
                    "mode": mode_id,
                })
    return {
        "schema": 1,
        "dry_run": True,
        "status": "planned_not_run",
        "device": {"serial": serial, "expected_model": "AYN Thor", "verified": False},
        "app": {"package": PACKAGE, "expected_apk_sha256": apk, "verified": False},
        "fixture": {"id": fixture, "title_id": title, "expected_game_update": RELEASE,
                    "copied_zip_sha256": digest, "copy_attested_by_operator": True,
                    "archive_contents_or_provenance_verified": False,
                    "qa_import_and_checkpoint_verified": False},
        "window_seconds": args.window_seconds,
        "route": route,
        "modes": [mode(row) for row in MODES],
        "extra_control": mode(CAMERA_CONTROL),
        "comparison_order": comparison_order,
        "run_sheet": run_sheet,
        "planned_recording_seconds_excluding_warmup": len(run_sheet) * args.window_seconds,
        "not_executed": (
            "No connection, launch, input, logcat clear, settings change, capture, save import, or device cleanup. "
            "Neither the installed app nor the device or imported fixture has been verified."
        ),
        "future_run_requirements": [
            "Verify the exact APK and QA sandbox, selected device and copied in-game fixture; "
            "only proceed when the operator has armed idle QA and the QA game is foreground.",
            "Use the same profile, top-screen scene and route, power conditions, measured starting "
            "temperature and equal warmed windows. Begin capture after warm-up; replay the planned steps, "
            "then hold upper-screen movement and look inputs neutral until the window ends. "
            "Require each mode to remain observed through its run.",
            "For active World, record a repeatable lower-screen pan/zoom pattern. For Camera, verify an "
            "equivalent guest-Camera-open workload; don't treat camera-closed runs as its matched baseline.",
        ],
        "evidence_scope": {
            "planned_metrics": ["game renderer FPS and available pacing summaries", "preview delivery and "
                                "available QA timing", "temperature when verified"],
            "share_only_if_authorized": "Sanitized aggregates and scenario labels. Omit private fixtures, "
                                        "raw traces/logs, personal screenshots, device serials and credentials.",
            "limits": "No timings are measured by this planner. Keep missing metrics unknown; preview timings "
                      "do not measure game FPS or physical scanout.",
        },
    }


def write_worksheet(plan, output):
    """Print a blank worksheet, not a result or a copy of the private plan."""
    fields = (
        "run_label", "comparison", "pass", "mode", "planned_window_seconds",
        "observed_window_seconds", "mode_confirmed", "starting_temperature_c",
        "game_fps", "game_frame_gap_p95_ms", "preview_updates_per_second",
    )
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(fields)
    for run in plan["run_sheet"]:
        writer.writerow((
            run["label"], run["comparison"], run["pass"], run["mode"], plan["window_seconds"],
            "", "", "", "", "", "",
        ))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--dry-run", required=True, action="store_true", help="Required; no live mode exists")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk-sha256", required=True)
    parser.add_argument("--fixture-id", required=True)
    parser.add_argument("--title-id", required=True)
    parser.add_argument("--copied-fixture-zip", type=Path, required=True)
    parser.add_argument("--fixture-sha256", required=True)
    parser.add_argument("--confirm-disposable-fixture", required=True, action="store_true",
                        help="Attest that the ZIP is a disposable copy, not an original personal save")
    parser.add_argument("--route", type=Path, required=True, help="A standalone checkpoint route JSON")
    parser.add_argument("--checkpoint", required=True)
    parser.add_argument("--window-seconds", type=int, choices=range(20, 181), metavar="20..180", default=60)
    parser.add_argument("--format", choices=("json", "worksheet-csv"), default="json",
                        help="Private JSON plan or blank CSV with only run labels and planned windows")
    args = parser.parse_args(argv)
    try:
        plan = build_plan(args)
    except OSError:
        parser.exit(2, "Could not plan Companion QA comparison: an input file could not be read.\n")
    except (TypeError, ValueError, RecursionError) as exc:
        parser.exit(2, f"Could not plan Companion QA comparison: {exc}\n")
    if args.format == "worksheet-csv":
        write_worksheet(plan, sys.stdout)
    else:
        print(json.dumps(plan, indent=2, allow_nan=False))


if __name__ == "__main__":
    main()
