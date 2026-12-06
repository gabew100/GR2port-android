# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

"""Synthetic ticket traces only; set TRACE_PROCESSOR to verify the ATrace importer."""
import csv
import io
import os
import sqlite3
import subprocess
import tempfile
import unittest
from pathlib import Path


SQL_PATH = Path(__file__).resolve().parents[1] / "scripts" / "companion_map_ticket_trace.sql"
QUERY = SQL_PATH.read_text(encoding="utf-8")
QA = "org.gr2port.android.companionqa"
PROD = "org.gr2port.android"
MS = 1_000_000
Q = "GR2MapQueue"
QT = "GR2MapTicket="
F = "GR2MapFenceObserved"
P = "GR2MapPresent"
PT = "GR2MapPublishedTicket="


class MapTicketTraceTest(unittest.TestCase):
    def query(self, events=(), processes=((1, 100, QA),), end=1000):
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.row_factory = sqlite3.Row
        db.create_function("trace_start", 0, lambda: 0)
        db.create_function("trace_end", 0, lambda: end * MS)
        db.executescript("""
            CREATE TABLE slice(id INTEGER PRIMARY KEY, name TEXT, ts INTEGER, dur INTEGER,
                               track_id INTEGER, parent_id INTEGER);
            CREATE TABLE thread_track(id INTEGER PRIMARY KEY, utid INTEGER);
            CREATE TABLE thread(utid INTEGER PRIMARY KEY, upid INTEGER);
            CREATE TABLE process(upid INTEGER PRIMARY KEY, pid INTEGER, name TEXT);
            INSERT INTO thread VALUES (1,1),(2,1),(3,2),(4,3),(5,4);
            INSERT INTO thread_track VALUES (1,1),(2,2),(3,3),(4,4),(5,5);
        """)
        db.executemany("INSERT INTO process VALUES (?,?,?)", processes)
        db.executemany("INSERT INTO slice VALUES (NULL,?,?,?,?,?)",
                       ((n, t * MS, d * MS, tr, parent) for n, t, d, tr, parent in events))
        return {(r["process_instance"], r["ticket"]): dict(r) for r in db.execute(QUERY)}

    def test_interleaving_uses_exact_owner_and_ticket_not_neighboring_events(self):
        rows = self.query([
            (Q + "Dedicated", 0, 7, 1, None), (QT + "9", 6, 0, 1, 1),
            (Q + "Pause", 10, 5, 1, None), (QT + "10", 12, 0, 1, 3),
            (F + "Pause=10", 25, 0, 2, None), (F + "Dedicated=9", 45, 0, 2, None),
            (P, 30, 10, 1, None), (PT + "10", 39, 0, 1, 7),
            (P, 50, 10, 1, None), (PT + "9", 52, 0, 1, 9),
        ])
        for id_, owner, timings in ((9, "dedicated", (45, 7, 52)), (10, "pause", (15, 14, 29))):
            r = rows[(1, id_)]
            self.assertEqual((r["outcome"], r["queue_owner"], r["fence_owner"]), ("complete", owner, owner))
            self.assertEqual((r["queue_to_fence_ms"], r["fence_to_publication_ms"],
                              r["queue_to_publication_ms"]), timings)
        self.assertEqual("marker_summary", rows[(1, None)]["outcome"])

    def test_native_fence_can_be_seen_before_ui_logs_the_returned_ticket(self):
        # Queue time is the parent entry. Queue release may let the renderer do work
        # before the already-enqueued id is written as the native call's child marker.
        rows = self.query([
            (Q + "Dedicated", 1, 20, 1, None), (QT + "1", 18, 0, 1, 1),
            (F + "Dedicated=1", 12, 0, 2, None),
            (P, 25, 5, 1, None), (PT + "1", 26, 0, 1, 4),
        ])
        self.assertEqual("complete", rows[(1, 1)]["outcome"])
        self.assertEqual(11, rows[(1, 1)]["queue_to_fence_ms"])

    def test_partial_traces_never_infer_stages_or_definitive_drops(self):
        rows = self.query([
            (Q + "Dedicated", 10, 10, 1, None), (QT + "1", 19, 0, 1, 1),
            (Q + "Dedicated", 30, 5, 1, None), (QT + "2", 34, 0, 1, 3),
            (P, 40, 10, 1, None), (PT + "2", 41, 0, 1, 5),
            (Q + "Pause", 50, 6, 1, None), (QT + "3", 55, 0, 1, 7),
            (F + "Pause=3", 90, 0, 2, None),
            (F + "Dedicated=4", 100, 0, 2, None),
            (P, 101, 3, 1, None), (PT + "4", 103, 0, 1, 11),
            (P, 110, 5, 1, None),  # Old or uncaptured label, not an asserted loss.
        ])
        for id_, status, counts in ((1, "queue_only", (1, 0, 0)), (2, "missing_fence", (1, 0, 1)),
                                    (3, "missing_publication", (1, 1, 0)), (4, "missing_queue", (0, 1, 1))):
            r = rows[(1, id_)]
            self.assertEqual(status, r["outcome"])
            self.assertEqual(counts, tuple(r[n] for n in ("queue_count", "fence_count", "publication_count")))
            self.assertIsNone(r["queue_to_publication_ms"])
        self.assertEqual(1, rows[(1, None)]["spans_without_labels"])

    def test_ambiguity_corruption_and_owner_mismatch_fail_closed(self):
        rows = self.query([
            (Q + "Dedicated", 10, 10, 1, None), (QT + "1", 12, 0, 1, 1),
            (F + "Dedicated=1", 30, 0, 2, None), (F + "Dedicated=1", 31, 0, 2, None),
            (Q + "Dedicated", 50, 8, 1, None), (QT + "2", 55, 0, 1, 5),
            (F + "Pause=2", 79, 0, 2, None), (P, 80, 4, 1, None), (PT + "2", 81, 0, 1, 8),
            (Q + "Pause", 120, 9, 1, None), (QT + "3", 128, 0, 1, 10),
            (F + "Pause=3", 119, 0, 2, None),
            (Q + "Pause", 201, -1, 1, None), (QT + "4", 202, 0, 1, 13),
            (Q + "Dedicated", 240, 20, 1, None), (QT + "5", 244, 0, 1, 15),
            (QT + "05", 250, 0, 1, 15),  # Valid span has a malformed sibling.
            (P, 300, 4, 1, None), (PT + "6", 301, 0, 2, 18),  # Foreign track.
            (F + "Dedicated=7", 999, 2, 2, None),  # Clipped marker.
            (PT + "8", 600, 0, 1, None),  # Coincidence doesn't give a publication.
            (F + "Dedicated=0", 600, 0, 2, None), (F + "Dedicated=-1", 600, 0, 2, None),
            (F + "Dedicated=9223372036854775808", 600, 0, 2, None),
            (F + "Dedicated=9223372036854775807", 600, 0, 2, None),
        ])
        expected = ["duplicate_stage", "owner_mismatch", "out_of_order"] + 5 * ["invalid_or_clipped_stage"]
        self.assertEqual(expected, [rows[(1, i)]["outcome"] for i in range(1, 9)])
        self.assertEqual(4, rows[(1, None)]["invalid_keys"])
        self.assertEqual("missing_queue", rows[(1, 9223372036854775807)]["outcome"])
        self.assertTrue(all(rows[(1, i)]["queue_to_fence_ms"] is None for i in range(1, 9)))

    def test_process_lifetimes_never_join_even_if_pid_and_ticket_repeat(self):
        rows = self.query([
            (Q + "Dedicated", 1, 8, 1, None), (QT + "1", 7, 0, 1, 1),
            (F + "Dedicated=1", 15, 0, 3, None),  # Second QA lifetime, same pid.
            (P, 17, 4, 4, None), (PT + "1", 18, 0, 4, 4),  # Production process.
            (P, 19, 4, 5, None), (PT + "1", 20, 0, 5, 6),  # Other process.
        ], processes=((1, 100, QA), (2, 100, QA), (3, 300, PROD), (4, 400, "other")))
        self.assertEqual({(1, None), (1, 1), (2, None), (2, 1)}, set(rows))
        self.assertEqual("queue_only", rows[(1, 1)]["outcome"])
        self.assertEqual("missing_queue", rows[(2, 1)]["outcome"])

    def test_legacy_or_missing_process_diagnostics(self):
        old_trace = self.query([(P, 1, 1, 1, None)])[(1, None)]
        self.assertEqual(("no_keyed_stages", 1), (old_trace["outcome"], old_trace["spans_without_labels"]))
        foreign = self.query([(F + "Dedicated=1", 1, 0, 1, None)], processes=((1, 1, PROD),))
        self.assertEqual("no_qa_process", foreign[(None, None)]["outcome"])

    @unittest.skipUnless(os.environ.get("TRACE_PROCESSOR"), "optional Perfetto ATrace importer")
    def test_perfetto_android_atrace_direct_child_and_cross_thread_join(self):
        # Encode a minimal synthetic ftrace trace without requiring protoc; timestamps use ns.
        def varint(value):
            data = bytearray()
            while value >= 128:
                data.append((value & 127) | 128)
                value >>= 7
            return bytes(data) + bytes([value])

        def number(tag, value):
            return varint(tag * 8) + varint(value)

        def field(tag, payload):
            if isinstance(payload, str):
                payload = payload.encode()
            return varint(tag * 8 + 2) + varint(len(payload)) + payload

        def marker(ms, tid, label):
            return field(2, number(1, ms * MS) + number(2, tid) + field(3, field(2, label)))

        def span(ms, tid, name):
            return marker(ms, tid, "B|901|" + name)

        def end(ms, tid):
            return marker(ms, tid, "E|901")

        process = field(1, number(1, 901) + number(2, 1) + field(3, QA))
        threads = b"".join(field(2, number(1, tid) + field(2, name) + number(3, 901))
                           for tid, name in ((902, "ui"), (903, "render")))
        events = (span(11, 902, Q + "Dedicated") + span(13, 902, QT + "42") + end(14, 902)
                  + end(15, 902) + span(25, 903, F + "Dedicated=42") + end(26, 903)
                  + span(36, 902, P) + span(39, 902, PT + "42") + end(40, 902) + end(41, 902))
        trace = field(1, number(8, 10 * MS) + field(2, process + threads))
        trace += field(1, field(1, number(1, 0) + events))
        with tempfile.TemporaryDirectory() as temp:
            fixture = Path(temp) / "map-ticket-fixture.pftrace"
            fixture.write_bytes(trace)
            result = subprocess.run([os.environ["TRACE_PROCESSOR"], "query", "--format", "csv",
                                     "-f", str(SQL_PATH), str(fixture)],
                                    text=True, capture_output=True, check=True)
        ticket, = [r for r in csv.DictReader(io.StringIO(result.stdout)) if r["row_type"] == "ticket"]
        self.assertEqual("complete", ticket["outcome"])
        self.assertEqual(("42", "dedicated"), (ticket["ticket"], ticket["queue_owner"]))
        self.assertEqual((14, 14, 28), tuple(float(ticket[name]) for name in (
            "queue_to_fence_ms", "fence_to_publication_ms", "queue_to_publication_ms")))


if __name__ == "__main__":
    unittest.main()
