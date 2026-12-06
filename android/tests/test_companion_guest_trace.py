# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Synthetic intervals only. Set TRACE_PROCESSOR to additionally exercise the native importer."""
import csv
import io
import os
import sqlite3
import subprocess
import tempfile
import unittest
from pathlib import Path


QUERY_PATH = Path(__file__).resolve().parents[1] / "scripts" / "companion_guest_trace.sql"
QUERY = QUERY_PATH.read_text()
MS = 1_000_000


class GuestTraceTest(unittest.TestCase):
    def query(self, events=(), states=(), end=1000):
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.create_function("trace_start", 0, lambda: 0)
        db.create_function("trace_end", 0, lambda: end * MS)
        db.executescript("""
            CREATE TABLE slice(id INTEGER PRIMARY KEY, name TEXT, ts INTEGER, dur INTEGER, track_id INTEGER);
            CREATE TABLE thread_track(id INTEGER PRIMARY KEY, utid INTEGER);
            CREATE TABLE thread(utid INTEGER PRIMARY KEY, upid INTEGER);
            CREATE TABLE process(upid INTEGER PRIMARY KEY, name TEXT);
            CREATE TABLE thread_state(utid INTEGER, ts INTEGER, dur INTEGER, state TEXT);
            INSERT INTO process VALUES (9, 'org.gr2port.android.companionqa'), (10, 'other');
            INSERT INTO thread VALUES (101, 9), (102, 10);
            INSERT INTO thread_track VALUES (1, 101), (2, 102);
        """)
        db.executemany("INSERT INTO slice VALUES (NULL, ?, ?, ?, ?)",
                       ((name, ts * MS, dur * MS, track) for name, ts, dur, track in events))
        db.executemany("INSERT INTO thread_state VALUES (?, ?, ?, ?)",
                       ((tid, ts * MS, dur * MS, state) for tid, ts, dur, state in states))
        return {name: cells for name, *cells in db.execute(QUERY)}

    def test_wall_cpu_preemption_and_clipping(self):
        rows = self.query([
            ("GR2GuestMetrics", 10, 10, 1), ("GR2GuestMetrics", 40, 20, 1),
            ("GR2GuestObjective", 60, 5, 1), ("GR2GuestJournal", 80, -1, 1),
            ("GR2GuestMarkers", 998, 3, 1), ("GR2GuestObjective", -1, 4, 1),
            ("GR2GuestMetrics", 200, 100, 2), ("unrelated", 10, 10, 1),
        ], [
            (101, 5, 10, "Running"), (101, 15, 30, "S"), (101, 45, 30, "Running"),
            (102, 0, 500, "Running"),
        ])
        self.assertEqual(4, len(rows))
        self.assertEqual([2, 2, 2, 15, 20, 10, 15, 20], rows["GR2GuestMetrics"])
        self.assertEqual([1, 1, 1, 5, 5, 5, 5, 5], rows["GR2GuestObjective"])
        self.assertEqual([0, 0, 0, None, None, None, None, None], rows["GR2GuestMarkers"])
        self.assertEqual(rows["GR2GuestMarkers"], rows["GR2GuestJournal"])

    def test_missing_scheduler_coverage_is_not_zero_cpu(self):
        rows = self.query([
            ("GR2GuestMarkers", 10, 10, 1), ("GR2GuestMarkers", 20, 10, 1),
            ("GR2GuestJournal", 45, 5, 1), ("GR2GuestObjective", 60, 5, 1),
        ], [
            (101, 5, 15, "S"), (101, 20, 4, "Running"), (101, 24, 6, "Unknown"),
            (101, 45, -1, "Running"), (102, 0, 1000, "Running"),
        ])
        # First marker fully asleep = genuine zero; second is only partly observed.
        self.assertEqual([2, 1, 2, 10, 10, 0, 0, None], rows["GR2GuestMarkers"])
        self.assertEqual([1, 0, 1, 5, 5, None, None, None], rows["GR2GuestJournal"])
        self.assertEqual(rows["GR2GuestJournal"], rows["GR2GuestObjective"])

    def test_nearest_rank_and_empty_trace(self):
        events = [("GR2GuestJournal", 40 * i, i + 1, 1) for i in range(21)]
        self.assertEqual([21, 21, 21, 11, 20, 11, 20, 231],
                         self.query(events, [(101, 0, 1000, "Running")])["GR2GuestJournal"])
        self.assertEqual([0, 0, None, None, None, None, None, None],
                         self.query(end=0)["GR2GuestJournal"])

    @unittest.skipUnless(os.environ.get("TRACE_PROCESSOR"), "optional Perfetto Trace Processor")
    def test_perfetto_atrace_and_sched_switch(self):
        # Minimal positive-varint / length-delimited protobuf encoding, to avoid a protoc or
        # pip dependency. All process, scheduler and slice events below are synthetic.
        def varint(n):
            data = bytearray()
            while n >= 128:
                data.append((n & 127) | 128)
                n >>= 7
            return bytes(data) + bytes([n])

        def integer(tag, n):
            return varint(tag * 8) + varint(n)

        def message(tag, data):
            if isinstance(data, str):
                data = data.encode()
            return varint(tag * 8 + 2) + varint(len(data)) + data

        def event(ms, tid, tag, payload):  # FtraceEventBundle.event
            return message(2, integer(1, (1000 + ms) * MS) + integer(2, tid) + message(tag, payload))

        def switch(ms, prev, nxt):
            def comm(tid):
                return "guest" if tid else "swapper"
            payload = (message(1, comm(prev)) + integer(2, prev) + integer(3, 100)
                       + integer(4, 0) + message(5, comm(nxt)) + integer(6, nxt) + integer(7, 100))
            return event(ms, prev, 4, payload)

        def marker(ms, text):
            return event(ms, 901, 3, message(2, text))

        process = integer(1, 900) + integer(2, 1) + message(3, "org.gr2port.android.companionqa")
        thread = integer(1, 901) + message(2, "guest") + integer(3, 900)
        tree = message(1, process) + message(2, thread)
        # 10 ms elapsed on the sampling thread, of which 2 ms are preempted.
        events = (switch(0, 0, 901) + marker(10, "B|900|GR2GuestMetrics") + switch(14, 901, 0)
                  + switch(16, 0, 901) + marker(20, "E|900") + switch(50, 901, 0))
        timeline = message(1, integer(8, 1000 * MS) + message(2, tree))
        timeline += message(1, message(1, integer(1, 0) + events))
        with tempfile.TemporaryDirectory() as temp:
            fixture = Path(temp) / "synthetic.pftrace"
            fixture.write_bytes(timeline)
            result = subprocess.run([os.environ["TRACE_PROCESSOR"], "query", "--format", "csv",
                                     "-f", str(QUERY_PATH), str(fixture)],
                                    text=True, capture_output=True, check=True)
        rows = {r["name"]: r for r in csv.DictReader(io.StringIO(result.stdout))}
        metrics = rows["GR2GuestMetrics"]
        self.assertEqual((1, 1), (int(metrics["samples"]), int(metrics["cpu_samples"])))
        self.assertEqual((10, 8), (float(metrics["p95_wall_ms"]), float(metrics["p95_cpu_ms"])))


if __name__ == "__main__":
    unittest.main()
