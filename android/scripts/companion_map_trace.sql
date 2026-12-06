-- SPDX-FileCopyrightText: 2026 GR2port Android contributors
-- SPDX-License-Identifier: GPL-2.0-or-later

-- Capture one warmed scenario for the whole trace. Rates use the full trace window.
-- Request = JNI request attempt; Read = worker poll (can miss); Present = accepted
-- Java view update, not game FPS, GPU completion, a unique displayed scanout, or
-- touch-to-photon. The explicit age child measures native draw stamp to Java
-- acceptance only. It can be absent on old captures or an unstamped pause map.
-- No request IDs are traced; do NOT pair nearest events to infer latency or success.
WITH
  sections(name) AS (
    VALUES ('GR2MapRequest'), ('GR2MapRead'), ('GR2MapPresent')
  ),
  apps AS (
    SELECT upid, pid, name AS package FROM process
    WHERE name IN ('org.gr2port.android', 'org.gr2port.android.companionqa')
  ),
  targets AS (
    SELECT * FROM apps UNION ALL SELECT NULL, NULL, NULL WHERE NOT EXISTS (SELECT 1 FROM apps)
  ),
  bounds AS (SELECT trace_start() AS lo, trace_end() AS hi),
  events AS (
    SELECT s.id, s.name, s.ts, s.dur, s.track_id, a.upid
    FROM slice s JOIN sections USING (name) JOIN thread_track tt ON tt.id = s.track_id
    JOIN thread th USING (utid) JOIN apps a ON a.upid = th.upid CROSS JOIN bounds
    WHERE s.dur >= 0 AND s.ts >= lo AND s.ts + s.dur <= hi
  ),
  timings AS (
    SELECT upid, name, dur, COUNT(*) OVER (PARTITION BY upid, name) AS n,
           ROW_NUMBER() OVER (PARTITION BY upid, name ORDER BY dur, id) AS rank
    FROM events
  ),
  intervals AS (
    SELECT upid, ts - LAG(ts) OVER (PARTITION BY upid, track_id ORDER BY ts, id) AS gap
    FROM events WHERE name = 'GR2MapPresent'
  ),
  gaps AS (
    SELECT upid, gap, COUNT(*) OVER (PARTITION BY upid) AS n,
           ROW_NUMBER() OVER (PARTITION BY upid ORDER BY gap) AS rank
    FROM intervals WHERE gap IS NOT NULL
  ),
  delivery AS (
    SELECT upid, COUNT(*) AS pairs,
           MAX(CASE WHEN rank = (n * 50 + 99) / 100 THEN gap END) AS p50,
           MAX(CASE WHEN rank = (n * 95 + 99) / 100 THEN gap END) AS p95,
           MAX(CASE WHEN rank = (n * 99 + 99) / 100 THEN gap END) AS p99
    FROM gaps GROUP BY upid
  ),
  age_labels AS (
    SELECT p.upid, p.id, SUBSTR(c.name, LENGTH('GR2MapSourceAgeMs=') + 1) AS age,
           c.track_id = p.track_id AND c.dur >= 0 AND c.ts >= p.ts
              AND c.ts + c.dur <= p.ts + p.dur AS valid_span
    FROM events p JOIN slice c ON c.parent_id = p.id
    WHERE p.name = 'GR2MapPresent' AND c.name GLOB 'GR2MapSourceAgeMs=*'
  ),
  ages AS (
    -- Canonical integer in [0, 500); keep aligned with CompanionUiState.MAP_INPUT_MS.
    -- Reject ambiguity, including a malformed sibling, rather than choosing one.
    SELECT upid, CAST(MAX(age) AS INTEGER) AS age
    FROM age_labels GROUP BY upid, id
    HAVING COUNT(*) = 1 AND MAX(valid_span) = 1
           AND MAX(age) = PRINTF('%d', CAST(MAX(age) AS INTEGER))
           AND CAST(MAX(age) AS INTEGER) >= 0 AND CAST(MAX(age) AS INTEGER) < 500
  ),
  age_ranks AS (
    SELECT upid, age, COUNT(*) OVER (PARTITION BY upid) AS n,
           ROW_NUMBER() OVER (PARTITION BY upid ORDER BY age) AS rank
    FROM ages
  ),
  age_summary AS (
    SELECT upid, COUNT(*) AS samples,
           MAX(CASE WHEN rank = (n * 50 + 99) / 100 THEN age END) AS p50,
           MAX(CASE WHEN rank = (n * 95 + 99) / 100 THEN age END) AS p95,
           MAX(CASE WHEN rank = (n * 99 + 99) / 100 THEN age END) AS p99
    FROM age_ranks GROUP BY upid
  ),
  stats AS (
    SELECT upid, name, COUNT(*) AS samples, AVG(dur) AS mean_dur,
           MAX(CASE WHEN rank = (n * 95 + 99) / 100 THEN dur END) AS p95_dur
    FROM timings GROUP BY upid, name
  )
SELECT sections.name, COALESCE(s.samples, 0) AS count,
       CASE WHEN hi > lo THEN ROUND(1e9 * s.samples / (hi - lo), 2) END AS per_second,
       ROUND(s.mean_dur / 1e6, 3) AS mean_duration_ms,
       ROUND(s.p95_dur / 1e6, 3) AS p95_duration_ms,
       ROUND(d.p95 / 1e6, 3) AS p95_present_gap_ms,
       a.package, a.pid, a.upid AS process_instance,
       CASE WHEN a.upid IS NULL THEN 'no_target_process'
            WHEN hi <= lo THEN 'no_measurement_window'
            WHEN s.samples IS NULL THEN 'no_complete_sections'
            ELSE 'observed' END AS evidence,
       CASE WHEN sections.name = 'GR2MapPresent' THEN COALESCE(d.pairs, 0) END AS present_gap_samples,
       ROUND(d.p50 / 1e6, 3) AS p50_present_gap_ms, ROUND(d.p99 / 1e6, 3) AS p99_present_gap_ms,
       CASE WHEN sections.name = 'GR2MapPresent' THEN COALESCE(g.samples, 0) END AS source_age_samples,
       g.p50 AS p50_source_age_ms, g.p95 AS p95_source_age_ms, g.p99 AS p99_source_age_ms
FROM targets a CROSS JOIN sections CROSS JOIN bounds
LEFT JOIN stats s ON s.upid = a.upid AND s.name = sections.name
LEFT JOIN delivery d ON d.upid = a.upid AND sections.name = 'GR2MapPresent'
LEFT JOIN age_summary g ON g.upid = a.upid AND sections.name = 'GR2MapPresent'
ORDER BY a.upid, sections.name;
