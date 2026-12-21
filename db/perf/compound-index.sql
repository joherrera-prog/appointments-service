-- RDBMS practice, task 4: the compound index behind UNIQUE (professional_id, starts_at).
-- The constraint already created a B-tree ordered by professional_id, then starts_at.
-- Run against appointments_perf after populate.sql. Each case runs with the planner free
-- to use the index and again with index scans disabled, as a "without index" baseline.
\set ON_ERROR_STOP on
\timing on

SELECT id AS professional_id FROM professionals WHERE name = 'Professional 1234' \gset

\d availability_slots

\echo '=== A. Both columns: one professional''s week ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, starts_at FROM availability_slots
WHERE professional_id = :'professional_id'
  AND starts_at >= '2030-01-08 00:00:00+00' AND starts_at < '2030-01-15 00:00:00+00'
ORDER BY starts_at;

\echo '=== B. Leading column only: every slot of one professional ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, starts_at FROM availability_slots
WHERE professional_id = :'professional_id'
ORDER BY starts_at;

\echo '=== C. Second column only: every professional at one hour ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, professional_id FROM availability_slots
WHERE starts_at = '2030-01-10 09:00:00+00';

\echo '=== Baseline: the same queries with index scans disabled ==='
BEGIN;
SET LOCAL enable_indexscan = off;
SET LOCAL enable_bitmapscan = off;
SET LOCAL enable_indexonlyscan = off;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, starts_at FROM availability_slots
WHERE professional_id = :'professional_id'
  AND starts_at >= '2030-01-08 00:00:00+00' AND starts_at < '2030-01-15 00:00:00+00'
ORDER BY starts_at;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, starts_at FROM availability_slots
WHERE professional_id = :'professional_id'
ORDER BY starts_at;
ROLLBACK;

\echo '=== D. Case C again with its own index on (starts_at) ==='
CREATE INDEX availability_slots_starts_at ON availability_slots (starts_at);
ANALYZE availability_slots;
SELECT pg_size_pretty(pg_relation_size('availability_slots_starts_at')) AS index_size;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, professional_id FROM availability_slots
WHERE starts_at = '2030-01-10 09:00:00+00';

-- The experiment keeps the schema as it was.
DROP INDEX availability_slots_starts_at;
