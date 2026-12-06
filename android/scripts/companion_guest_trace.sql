-- SPDX-FileCopyrightText: 2026 GR2port Android contributors
-- SPDX-License-Identifier: GPL-2.0-or-later

-- One warmed scenario per trace. Enable app ATrace for the QA package and sched/sched_switch.
-- Counts are sampler invocations, not successful reads. Wall time includes preemption;
-- CPU is time running on the sampler's own thread (not device, GPU or worker utilization).
WITH
  sections(name) AS (
    VALUES ('GR2GuestMetrics'), ('GR2GuestMarkers'), ('GR2GuestObjective'), ('GR2GuestJournal')
  ),
  bounds AS (SELECT trace_start() AS lo, trace_end() AS hi),
  events AS (
    SELECT s.id, s.name, s.ts, s.ts + s.dur AS end_ts, s.dur, t.utid
    FROM slice s JOIN sections ON sections.name = s.name
    JOIN thread_track t ON t.id = s.track_id
    JOIN thread th ON th.utid = t.utid JOIN process p ON p.upid = th.upid
    CROSS JOIN bounds
    WHERE p.name = 'org.gr2port.android.companionqa'
      AND s.dur >= 0 AND s.ts >= lo AND s.ts + s.dur <= hi
  ),
  overlaps AS (
    SELECT e.id, st.state,
           MIN(e.end_ts, st.ts + st.dur) - MAX(e.ts, st.ts) AS ns
    FROM events e JOIN thread_state st ON st.utid = e.utid
      AND st.ts < e.end_ts AND st.ts + st.dur > e.ts
    WHERE st.dur > 0 AND st.state NOT IN ('', '?', 'Unknown')
  ),
  coverage AS (
    SELECT id, SUM(ns) AS covered, SUM(CASE WHEN state = 'Running' THEN ns ELSE 0 END) AS running
    FROM overlaps GROUP BY id
  ),
  measured AS (
    SELECT e.name, e.dur, CASE WHEN c.covered = e.dur THEN c.running END AS cpu
    FROM events e LEFT JOIN coverage c USING (id)
  ),
  wall_ranks AS (
    SELECT name, dur, ROW_NUMBER() OVER (PARTITION BY name ORDER BY dur) AS rank FROM measured
  ),
  cpu_ranks AS (
    SELECT name, cpu, ROW_NUMBER() OVER (PARTITION BY name ORDER BY cpu) AS rank
    FROM measured WHERE cpu IS NOT NULL
  ),
  stats AS (
    SELECT name, COUNT(*) AS samples, COUNT(cpu) AS measured_cpu, AVG(dur) AS mean_wall,
           AVG(cpu) AS mean_cpu, SUM(cpu) AS total_cpu FROM measured GROUP BY name
  )
SELECT sections.name, COALESCE(samples, 0) AS samples, COALESCE(measured_cpu, 0) AS cpu_samples,
       CASE WHEN hi > lo THEN ROUND(1e9 * COALESCE(samples, 0) / (hi - lo), 2) END AS per_second,
       ROUND(mean_wall / 1e6, 3) AS mean_wall_ms, ROUND(w.dur / 1e6, 3) AS p95_wall_ms,
       ROUND(mean_cpu / 1e6, 3) AS mean_cpu_ms, ROUND(c.cpu / 1e6, 3) AS p95_cpu_ms,
       CASE WHEN samples = measured_cpu AND hi > lo
            THEN ROUND(1000.0 * total_cpu / (hi - lo), 3) END AS cpu_ms_per_trace_second
FROM sections CROSS JOIN bounds LEFT JOIN stats USING (name)
LEFT JOIN wall_ranks w ON w.name = sections.name AND w.rank = (95 * samples + 99) / 100
LEFT JOIN cpu_ranks c ON c.name = sections.name AND c.rank = (95 * measured_cpu + 99) / 100
ORDER BY sections.name;
