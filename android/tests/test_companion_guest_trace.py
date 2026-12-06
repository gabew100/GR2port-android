# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Exercise the Perfetto SQL on synthetic intervals; no game data or capture required."""
import sqlite3
import unittest
from pathlib import Path


QUERY = (Path(__file__).resolve().parents[1] / "scripts" / "companion_guest_trace.sql").read_text()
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


if __name__ == "__main__":
    unittest.main()
