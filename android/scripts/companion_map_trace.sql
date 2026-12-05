-- SPDX-FileCopyrightText: 2026 GR2port Android contributors
-- SPDX-License-Identifier: GPL-2.0-or-later

-- Use one capture per scenario, with the measurement window filling the trace.
WITH
  sections(name) AS (
    VALUES ('GR2MapRequest'), ('GR2MapRead'), ('GR2MapPresent')
  ),
  bounds AS (
    SELECT trace_start() AS start_ns, trace_end() AS end_ns
  ),
  events AS (
    SELECT slice.name, ts, dur, track_id
    FROM slice JOIN sections USING (name) CROSS JOIN bounds
    WHERE dur >= 0 AND ts >= start_ns AND ts + dur <= end_ns
  ),
  durations AS (
    SELECT name, dur, COUNT(*) OVER (PARTITION BY name) AS samples,
           ROW_NUMBER() OVER (PARTITION BY name ORDER BY dur) AS rank
    FROM events
  ),
  intervals AS (
    SELECT ts - LAG(ts) OVER (PARTITION BY track_id ORDER BY ts) AS gap
    FROM events WHERE name = 'GR2MapPresent'
  ),
  ranked_intervals AS (
    SELECT gap, COUNT(*) OVER () AS samples, ROW_NUMBER() OVER (ORDER BY gap) AS rank
    FROM intervals WHERE gap IS NOT NULL
  ),
  counts AS (
    SELECT name, COUNT(*) AS samples, AVG(dur) AS mean_ns FROM events GROUP BY name
  )
SELECT name,
       COALESCE(counts.samples, 0) AS count,
       CASE WHEN end_ns > start_ns
            THEN ROUND(1e9 * COALESCE(counts.samples, 0) / (end_ns - start_ns), 2)
       END AS per_second,
       ROUND(mean_ns / 1e6, 3) AS mean_duration_ms,
       ROUND(durations.dur / 1e6, 3) AS p95_duration_ms,
       CASE WHEN name = 'GR2MapPresent' THEN (
           SELECT ROUND(gap / 1e6, 3)
           FROM ranked_intervals WHERE rank = (samples * 95 + 99) / 100
       ) END AS p95_present_gap_ms
FROM sections CROSS JOIN bounds LEFT JOIN counts USING (name)
LEFT JOIN durations USING (name)
WHERE durations.name IS NULL OR durations.rank = (durations.samples * 95 + 99) / 100
ORDER BY name;
