-- SPDX-FileCopyrightText: 2026 GR2port Android contributors
-- SPDX-License-Identifier: GPL-2.0-or-later

-- QA marker contract, one warmed scenario per trace:
--   GR2MapQueueDedicated or GR2MapQueuePause with direct GR2MapTicket=<id> child.
--   GR2MapFenceObservedDedicated=<id> or GR2MapFenceObservedPause=<id>.
--   GR2MapPresent with direct GR2MapPublishedTicket=<id> child.
-- <id> is a canonical positive signed 64-bit decimal. The key is (process UPID, id).
-- A completed sample spans entry to the native enqueue call, successful fence
-- observation, and accepted Java view publication. No stage measures scanout,
-- actual GPU execution, the exact hardware fence signal timestamp, or game FPS.
-- "No later stage observed" is never a confirmed runtime cancellation or drop.
WITH
  qa AS (
    SELECT upid, pid FROM process WHERE name = 'org.gr2port.android.companionqa'
  ),
  bounds AS (SELECT trace_start() AS lo, trace_end() AS hi),
  scoped AS (
    SELECT s.id, s.name, s.parent_id, s.track_id, s.ts, s.dur, qa.upid
    FROM slice s JOIN thread_track tt ON tt.id = s.track_id
    JOIN thread th USING (utid) JOIN qa ON qa.upid = th.upid
    WHERE s.name IN ('GR2MapQueueDedicated', 'GR2MapQueuePause', 'GR2MapPresent')
       OR s.name GLOB 'GR2MapTicket=*'
       OR s.name GLOB 'GR2MapFenceObservedDedicated=*'
       OR s.name GLOB 'GR2MapFenceObservedPause=*'
       OR s.name GLOB 'GR2MapPublishedTicket=*'
  ),
  patterns(prefix, stage, owner) AS (
    VALUES ('GR2MapTicket=', 'queue', NULL),
           ('GR2MapFenceObservedDedicated=', 'fence', 'dedicated'),
           ('GR2MapFenceObservedPause=', 'fence', 'pause'),
           ('GR2MapPublishedTicket=', 'publish', NULL)
  ),
  marked AS (
    SELECT s.*, stage, patterns.owner,
           SUBSTR(s.name, LENGTH(prefix) + 1) AS label
    FROM scoped s JOIN patterns ON SUBSTR(s.name, 1, LENGTH(prefix)) = prefix
  ),
  siblings AS (
    SELECT stage, upid, parent_id, COUNT(*) AS n
    FROM marked WHERE stage IN ('queue', 'publish') AND parent_id IS NOT NULL
    GROUP BY stage, upid, parent_id
  ),
  checked AS (
    SELECT m.upid, m.stage, m.id,
           CASE WHEN CAST(label AS INTEGER) > 0
                     AND label = PRINTF('%d', CAST(label AS INTEGER))
                THEN CAST(label AS INTEGER) END AS ticket,
           CASE WHEN m.stage = 'queue' THEN
                CASE p.name WHEN 'GR2MapQueueDedicated' THEN 'dedicated'
                            WHEN 'GR2MapQueuePause' THEN 'pause' END
                ELSE m.owner END AS owner,
           CASE WHEN m.stage = 'queue' THEN p.ts ELSE m.ts END AS ts,
           COALESCE(hi > lo AND m.dur >= 0 AND m.ts >= lo AND m.ts + m.dur <= hi
             AND (m.stage = 'fence' OR (
               p.track_id = m.track_id AND p.dur >= 0 AND p.ts >= lo AND p.ts + p.dur <= hi
               AND m.ts >= p.ts AND m.ts + m.dur <= p.ts + p.dur AND sib.n = 1
               AND ((m.stage = 'queue' AND p.name IN ('GR2MapQueueDedicated', 'GR2MapQueuePause'))
                    OR (m.stage = 'publish' AND p.name = 'GR2MapPresent'))
             )), 0) AS valid_span
    FROM marked m LEFT JOIN scoped p ON p.id = m.parent_id AND p.upid = m.upid
    LEFT JOIN siblings sib ON sib.upid = m.upid AND sib.parent_id = p.id AND sib.stage = m.stage
    CROSS JOIN bounds
  ),
  collected AS (
    SELECT upid, ticket, SUM(stage = 'queue') AS queue_count, SUM(stage = 'fence') AS fence_count,
           SUM(stage = 'publish') AS publication_count, SUM(NOT valid_span) AS invalid_span_count,
           MAX(CASE WHEN stage = 'queue' THEN owner END) AS queue_owner,
           MAX(CASE WHEN stage = 'fence' THEN owner END) AS fence_owner,
           MAX(CASE WHEN stage = 'queue' THEN ts END) AS queue_ts,
           MAX(CASE WHEN stage = 'fence' THEN ts END) AS fence_ts,
           MAX(CASE WHEN stage = 'publish' THEN ts END) AS publish_ts
    FROM checked WHERE ticket IS NOT NULL GROUP BY upid, ticket
  ),
  classified AS (
    -- Exactly one outcome, with integrity failures taking precedence over missing stages.
    SELECT *, CASE
      WHEN queue_count > 1 OR fence_count > 1 OR publication_count > 1 THEN 'duplicate_stage'
      WHEN invalid_span_count > 0 THEN 'invalid_or_clipped_stage'
      WHEN queue_owner <> fence_owner THEN 'owner_mismatch'
      WHEN queue_ts > fence_ts OR queue_ts > publish_ts OR fence_ts > publish_ts THEN 'out_of_order'
      WHEN queue_count = 0 THEN 'missing_queue'
      WHEN fence_count = 0 AND publication_count = 0 THEN 'queue_only'
      WHEN fence_count = 0 THEN 'missing_fence'
      WHEN publication_count = 0 THEN 'missing_publication'
      ELSE 'complete' END AS outcome
    FROM collected
  ),
  no_key AS (
    SELECT upid, COUNT(*) AS invalid_keys FROM checked WHERE ticket IS NULL GROUP BY upid
  ),
  parents_without_labels AS (
    SELECT s.upid, COUNT(*) AS spans_without_labels
    FROM scoped s LEFT JOIN siblings sib ON s.upid = sib.upid AND s.id = sib.parent_id
         AND sib.stage = CASE WHEN s.name = 'GR2MapPresent' THEN 'publish' ELSE 'queue' END
    WHERE s.name IN ('GR2MapQueueDedicated', 'GR2MapQueuePause', 'GR2MapPresent')
        AND sib.n IS NULL
    GROUP BY s.upid
  ),
  targets AS (
    SELECT * FROM qa UNION ALL SELECT NULL, NULL WHERE NOT EXISTS (SELECT 1 FROM qa)
  )
SELECT 'ticket' AS row_type, c.upid AS process_instance, qa.pid, ticket, outcome,
       queue_owner, fence_owner, queue_count, fence_count, publication_count, invalid_span_count,
       CASE WHEN outcome = 'complete' THEN ROUND((fence_ts - queue_ts) / 1e6, 3) END AS queue_to_fence_ms,
       CASE WHEN outcome = 'complete' THEN ROUND((publish_ts - fence_ts) / 1e6, 3) END AS fence_to_publication_ms,
       CASE WHEN outcome = 'complete' THEN ROUND((publish_ts - queue_ts) / 1e6, 3) END AS queue_to_publication_ms,
       NULL AS invalid_keys, NULL AS spans_without_labels
FROM classified c JOIN qa USING (upid)
UNION ALL
SELECT 'trace', t.upid, t.pid, NULL,
       CASE WHEN t.upid IS NULL THEN 'no_qa_process'
            WHEN NOT EXISTS (SELECT 1 FROM collected c WHERE c.upid = t.upid) THEN 'no_keyed_stages'
            ELSE 'marker_summary' END,
       NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL,
       COALESCE(n.invalid_keys, 0), COALESCE(p.spans_without_labels, 0)
FROM targets t LEFT JOIN no_key n ON t.upid = n.upid
LEFT JOIN parents_without_labels p ON t.upid = p.upid
ORDER BY process_instance, ticket;
