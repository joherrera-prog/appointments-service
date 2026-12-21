-- RDBMS practice, task 3: "my appointments" for one client, without and with an index.
-- PostgreSQL indexes primary keys and UNIQUE constraints, but not foreign keys,
-- so appointments.client_id starts without an index.
-- Run against appointments_perf after populate.sql. Each query runs twice; compare the
-- second run of each, when the data is already in memory.
\set ON_ERROR_STOP on
\timing on

SELECT id AS client_id FROM clients WHERE name = 'Client 4242' \gset

DROP INDEX IF EXISTS appointments_client_id;

\echo '=== Without an index on appointments (client_id) ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT a.booking_code, a.status, s.starts_at
FROM appointments a
JOIN availability_slots s ON s.id = a.slot_id
WHERE a.client_id = :'client_id'
ORDER BY s.starts_at;

EXPLAIN (ANALYZE, BUFFERS)
SELECT a.booking_code, a.status, s.starts_at
FROM appointments a
JOIN availability_slots s ON s.id = a.slot_id
WHERE a.client_id = :'client_id'
ORDER BY s.starts_at;

\echo '=== Creating the index ==='
CREATE INDEX appointments_client_id ON appointments (client_id);
ANALYZE appointments;
SELECT pg_size_pretty(pg_relation_size('appointments_client_id')) AS index_size;

\echo '=== With the index ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT a.booking_code, a.status, s.starts_at
FROM appointments a
JOIN availability_slots s ON s.id = a.slot_id
WHERE a.client_id = :'client_id'
ORDER BY s.starts_at;

EXPLAIN (ANALYZE, BUFFERS)
SELECT a.booking_code, a.status, s.starts_at
FROM appointments a
JOIN availability_slots s ON s.id = a.slot_id
WHERE a.client_id = :'client_id'
ORDER BY s.starts_at;
