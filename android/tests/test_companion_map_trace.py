# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Use synthetic events only. Set TRACE_PROCESSOR to test the native importer as well."""
import csv
import io
import json
import os
import re
import sqlite3
import subprocess
import tempfile
import unittest
from pathlib import Path


QUERY_PATH = Path(__file__).resolve().parents[1] / "scripts" / "companion_map_trace.sql"
QUERY = QUERY_PATH.read_text()
UI_STATE = QUERY_PATH.parents[1] / "app" / "java" / "org" / "gr2port" / "android" / "CompanionUiState.java"
MAP_INPUT_MS = int(re.search(r"\bMAP_INPUT_MS\s*=\s*(\d+)", UI_STATE.read_text(encoding="utf-8"))[1])
PROD, QA = "org.gr2port.android", "org.gr2port.android.companionqa"
PRESENT, READ, REQUEST = "GR2MapPresent", "GR2MapRead", "GR2MapRequest"
AGE = "GR2MapSourceAgeMs="
MS = 1_000_000


class CompanionMapTraceTest(unittest.TestCase):
    def query(self, events=(), procs=((9, 101, QA),), end=1000, ages=()):
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.row_factory = sqlite3.Row
        db.create_function("trace_start", 0, lambda: 0)
        db.create_function("trace_end", 0, lambda: end * MS)
        db.executescript("""
            CREATE TABLE slice (id INTEGER PRIMARY KEY, name TEXT, ts INTEGER, dur INTEGER,
                                track_id INTEGER, parent_id INTEGER);
            CREATE TABLE thread_track(id INTEGER PRIMARY KEY, utid INTEGER);
            CREATE TABLE thread(utid INTEGER PRIMARY KEY, upid INTEGER);
            CREATE TABLE process(upid INTEGER PRIMARY KEY, pid INTEGER, name TEXT);
            INSERT INTO thread VALUES (1,9),(2,9),(3,10),(4,11),(5,12);
            INSERT INTO thread_track VALUES (1,1),(2,2),(3,3),(4,4),(5,5);
        """)
        db.executemany("INSERT INTO process VALUES (?,?,?)", procs)
        db.executemany("INSERT INTO slice VALUES (NULL, ?, ?, ?, ?, NULL)",
                       ((name, ts * MS, dur * MS, track) for name, ts, dur, track in events))
        db.executemany("INSERT INTO slice VALUES (NULL, ?, ?, ?, ?, ?)",
                       ((AGE + value, ts * MS, dur * MS, track, parent)
                        for value, ts, dur, track, parent in ages))
        return {(r["process_instance"], r["name"]): r for r in db.execute(QUERY)}

    def test_attempts_polls_and_accepted_map_publications(self):
        rows = self.query([
            (PRESENT, 0, 2, 1), (PRESENT, 80, 4, 1), (PRESENT, 180, 3, 1),
            (PRESENT, 999, 2, 1),  # Crosses the capture end.
            (PRESENT, -1, 2, 1), (PRESENT, 996, -1, 1),
            (READ, 200, 1, 2), (READ, 210, -1, 2), ("unrelated", 220, 25, 1),
        ])
        present = rows[(9, PRESENT)]
        self.assertEqual([3, 3, 3, 4, 2, 80, 100, 100], [present[k] for k in (
            "count", "per_second", "mean_duration_ms", "p95_duration_ms", "present_gap_samples",
            "p50_present_gap_ms", "p95_present_gap_ms", "p99_present_gap_ms")])
        self.assertEqual(1, rows[(9, READ)]["count"])
        self.assertIsNone(rows[(9, READ)]["p95_present_gap_ms"])
        self.assertIsNone(rows[(9, REQUEST)]["per_second"])  # No evidence vs a measured zero.
        self.assertEqual(0, present["source_age_samples"])
        self.assertIsNone(present["p95_source_age_ms"])

    def test_no_cross_process_or_thread_gap_and_no_foreign_app(self):
        # Two app lifetimes reuse a pid; a foreign app deliberately uses identical slice names.
        rows = self.query([(PRESENT, 10, 1, 1), (PRESENT, 100, 1, 1),
                           (PRESENT, 50, 1, 2), (PRESENT, 200, 1, 3),
                           (PRESENT, 30, 1, 4), (PRESENT, 400, 1, 5)],
                          [(9, 101, QA), (10, 101, QA), (11, 202, "other"), (12, 301, PROD)])
        self.assertEqual(9, len(rows))
        self.assertEqual(3, rows[(9, PRESENT)]["count"])
        self.assertEqual(1, rows[(9, PRESENT)]["present_gap_samples"])
        self.assertEqual(90, rows[(9, PRESENT)]["p99_present_gap_ms"])
        self.assertIsNone(rows[(10, PRESENT)]["p95_present_gap_ms"])
        self.assertEqual(PROD, rows[(12, PRESENT)]["package"])

    def test_absent_evidence_is_not_zero_delivery_rate(self):
        for rows, key, reason in [
            (self.query(procs=[]), None, "no_target_process"),
            (self.query(procs=[(11, 80, "other")]), None, "no_target_process"),
            (self.query(), 9, "no_complete_sections"),
            (self.query(end=0), 9, "no_measurement_window"),
        ]:
            r = rows[(key, PRESENT)]
            self.assertEqual(0, r["count"])
            self.assertEqual(reason, r["evidence"])
            self.assertIsNone(r["per_second"])
            self.assertIsNone(r["p50_present_gap_ms"])

    def test_nearest_rank_tails(self):
        t, events = 0, [(PRESENT, 0, 0, 1)]
        for gap in range(1, 101):
            t += gap
            events.append((PRESENT, t, 0, 1))
        r = self.query(events, end=t + 1)[(9, PRESENT)]
        self.assertEqual((100, 50, 95, 99), tuple(r[k] for k in (
            "present_gap_samples", "p50_present_gap_ms", "p95_present_gap_ms", "p99_present_gap_ms")))

    def test_exact_children_only_and_age_coverage(self):
        events = [(PRESENT, 10 * i, 4, 1) for i in range(1, 17)]
        events += [(READ, 170, 4, 2), (PRESENT, 999, 5, 1)]
        row = self.query(events, ages=[
            ("0", 11, 1, 1, 1), (str(MAP_INPUT_MS - 1), 21, 1, 1, 2),  # Valid boundaries.
            (str(MAP_INPUT_MS), 31, 1, 1, 3), ("23ms", 41, 1, 1, 4), ("01", 51, 1, 1, 5),
            ("-1", 61, 1, 1, 6), ("", 71, 1, 1, 7), ("0.0", 81, 1, 1, 8),
            ("10", 91, 1, 1, 9), ("99", 92, 1, 1, 9),  # Conflicting children are rejected.
            ("10", 101, 1, 1, 10), ("bad", 102, 1, 1, 10),  # Malformed sibling still ambiguous.
            ("34", 110, 1, 2, 11),  # Foreign track.
            ("22", 119, 1, 1, 12),  # Timestamp outside its parent.
            ("24", 131, -1, 1, 13),  # Unfinished.
            ("63", 141, 1, 1, None),  # Coincident but unparented.
            ("70", 151, 1, 1, 15), ("70", 153, 2, 1, 15),  # Corrupt sibling clips the parent.
            ("40", 171, 1, 2, 17),  # Attached to Read, not Present.
            ("55", 999, 1, 1, 18),  # Parent crosses the end of the trace.
        ])[(9, PRESENT)]
        self.assertEqual((16, 2, 0, MAP_INPUT_MS - 1, MAP_INPUT_MS - 1), tuple(row[k] for k in (
            "count", "source_age_samples", "p50_source_age_ms", "p95_source_age_ms",
            "p99_source_age_ms")))

    @unittest.skipUnless(os.environ.get("TRACE_PROCESSOR"), "optional native Perfetto Trace Processor")
    def test_perfetto_accepts_real_track_and_process_schema(self):
        # Chromium Trace Event format: timestamps and durations are microseconds.
        def event(pid, ts):
            return dict(pid=pid, tid=pid + 1, ph="X", name=PRESENT, ts=ts, dur=1000)
        trace = [dict(pid=pid, tid=pid + 1, ph="M", name="process_name", args={"name": name})
                 for pid, name in ((1001, QA), (2002, "other"))]
        trace += [event(1001, 1000), dict(pid=1001, tid=1002, ph="X", name=AGE + "21", ts=1250,
                                         dur=10), event(1001, 101000), event(2002, 52000)]
        with tempfile.TemporaryDirectory() as tmp:
            fixture = Path(tmp) / "synthetic.json"
            fixture.write_text(json.dumps({"traceEvents": trace}))
            result = subprocess.run([os.environ["TRACE_PROCESSOR"], "query", "--format", "csv",
                                     "-f", str(QUERY_PATH), str(fixture)], text=True, capture_output=True, check=True)
        rows = {r["name"]: r for r in csv.DictReader(io.StringIO(result.stdout))}
        self.assertEqual(QA, rows[PRESENT]["package"])
        self.assertEqual("observed", rows[PRESENT]["evidence"])
        self.assertEqual(2, int(rows[PRESENT]["count"]))
        self.assertEqual(100, float(rows[PRESENT]["p99_present_gap_ms"]))
        self.assertEqual(1, int(rows[PRESENT]["source_age_samples"]))
        self.assertEqual(21, int(rows[PRESENT]["p95_source_age_ms"]))


if __name__ == "__main__":
    unittest.main()
