# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Use synthetic events only. Set TRACE_PROCESSOR to test the native importer as well."""
import csv
import io
import json
import os
import sqlite3
import subprocess
import tempfile
import unittest
from pathlib import Path


QUERY_PATH = Path(__file__).resolve().parents[1] / "scripts" / "companion_map_trace.sql"
QUERY = QUERY_PATH.read_text()
PROD, QA = "org.gr2port.android", "org.gr2port.android.companionqa"
PRESENT, READ, REQUEST = "GR2MapPresent", "GR2MapRead", "GR2MapRequest"
MS = 1_000_000


class CompanionMapTraceTest(unittest.TestCase):
    def query(self, events=(), procs=((9, 101, QA),), end=1000):
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.row_factory = sqlite3.Row
        db.create_function("trace_start", 0, lambda: 0)
        db.create_function("trace_end", 0, lambda: end * MS)
        db.executescript("""
            CREATE TABLE slice (id INTEGER PRIMARY KEY, name TEXT, ts INTEGER, dur INTEGER, track_id INTEGER);
            CREATE TABLE thread_track(id INTEGER PRIMARY KEY, utid INTEGER);
            CREATE TABLE thread(utid INTEGER PRIMARY KEY, upid INTEGER);
            CREATE TABLE process(upid INTEGER PRIMARY KEY, pid INTEGER, name TEXT);
            INSERT INTO thread VALUES (1,9),(2,9),(3,10),(4,11),(5,12);
            INSERT INTO thread_track VALUES (1,1),(2,2),(3,3),(4,4),(5,5);
        """)
        db.executemany("INSERT INTO process VALUES (?,?,?)", procs)
        db.executemany("INSERT INTO slice VALUES (NULL, ?, ?, ?, ?)",
                       ((name, ts * MS, dur * MS, track) for name, ts, dur, track in events))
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

    @unittest.skipUnless(os.environ.get("TRACE_PROCESSOR"), "optional native Perfetto Trace Processor")
    def test_perfetto_accepts_real_track_and_process_schema(self):
        # Chromium Trace Event format: timestamps and durations are microseconds.
        def event(pid, ts):
            return dict(pid=pid, tid=pid + 1, ph="X", name=PRESENT, ts=ts, dur=1000)
        trace = [dict(pid=pid, tid=pid + 1, ph="M", name="process_name", args={"name": name})
                 for pid, name in ((1001, QA), (2002, "other"))]
        trace += [event(1001, 1000), event(1001, 101000), event(2002, 52000)]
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


if __name__ == "__main__":
    unittest.main()
