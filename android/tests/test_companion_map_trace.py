# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import sqlite3
import unittest
from pathlib import Path


QUERY = (Path(__file__).resolve().parents[1] / "scripts" / "companion_map_trace.sql").read_text()


class CompanionMapTraceTest(unittest.TestCase):
    def query(self, events, end=1_000_000_000):
        conn = sqlite3.connect(":memory:")
        self.addCleanup(conn.close)
        conn.create_function("trace_start", 0, lambda: 0)
        conn.create_function("trace_end", 0, lambda: end)
        conn.execute("CREATE TABLE slice (name TEXT, ts INTEGER, dur INTEGER, track_id INTEGER)")
        conn.executemany("INSERT INTO slice VALUES (?, ?, ?, ?)", events)
        return {name: values for name, *values in conn.execute(QUERY)}

    def test_bounded_sections_and_present_gap(self):
        rows = self.query([
            ("GR2MapPresent", 0, 2_000_000, 1),
            ("GR2MapPresent", 80_000_000, 4_000_000, 1),
            ("GR2MapPresent", 180_000_000, 3_000_000, 1),
            ("GR2MapPresent", 999_000_000, 2_000_000, 1),  # Cropped at the end.
            ("GR2MapRead", 200_000_000, 1_000_000, 2),
            ("GR2MapRead", 210_000_000, -1, 2),  # Unfinished.
            ("unrelated", 220_000_000, 25_000_000, 3),
        ])
        self.assertEqual([3, 3, 3, 4, 100], rows["GR2MapPresent"])
        self.assertEqual([1, 1, 1, 1, None], rows["GR2MapRead"])
        self.assertEqual([0, 0, None, None, None], rows["GR2MapRequest"])

    def test_undefined_rate_when_trace_is_empty(self):
        self.assertEqual([0, None, None, None, None],
                         self.query([], end=0)["GR2MapPresent"])


if __name__ == "__main__":
    unittest.main()
