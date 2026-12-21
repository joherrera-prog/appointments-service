-- RDBMS practice: fill a disposable database with a large, realistic data set.
-- Run it against a separate database (appointments_perf) that already has db/schema.sql,
-- never against the application database. It replaces any data already there.
--   2,000 professionals x 1,000 hourly slots = 2,000,000 availability slots
--   200,000 clients and 2,000,000 appointments (one per slot, about 10 per client)
--   90% of the appointments are CONFIRMED and 10% CANCELLED
\set ON_ERROR_STOP on
\timing on

BEGIN;

TRUNCATE appointments, availability_slots, professional_profiles, clients, professionals;

INSERT INTO professionals (id, name, time_zone)
SELECT gen_random_uuid(), 'Professional ' || n, 'UTC'
FROM generate_series(1, 2000) AS n;

-- Every professional publishes the same 1,000 hours, starting on 2030-01-01.
INSERT INTO availability_slots (id, professional_id, starts_at, published)
SELECT gen_random_uuid(), p.id, TIMESTAMPTZ '2030-01-01 00:00:00+00' + h * INTERVAL '1 hour', TRUE
FROM professionals p
CROSS JOIN generate_series(0, 999) AS h;

-- Number the clients so each appointment can pick one at random.
CREATE TEMPORARY TABLE numbered_clients ON COMMIT DROP AS
SELECT n, gen_random_uuid() AS id
FROM generate_series(1, 200000) AS n;

INSERT INTO clients (id, name, email)
SELECT id, 'Client ' || n, 'client' || n || '@example.com'
FROM numbered_clients;

-- Pick the client once per slot before joining, so random() is not re-evaluated by the join.
INSERT INTO appointments (id, booking_code, client_id, slot_id, status)
SELECT gen_random_uuid(),
       'PERF-' || lpad(row_number() OVER ()::text, 7, '0'),
       c.id,
       picked.slot_id,
       CASE WHEN random() < 0.9 THEN 'CONFIRMED' ELSE 'CANCELLED' END
FROM (
    SELECT s.id AS slot_id, 1 + floor(random() * 200000)::int AS client_number
    FROM availability_slots s
    OFFSET 0
) AS picked
JOIN numbered_clients c ON c.n = picked.client_number;

COMMIT;

-- Refresh the planner statistics after the bulk load.
ANALYZE;

SELECT (SELECT count(*) FROM professionals) AS professionals,
       (SELECT count(*) FROM clients) AS clients,
       (SELECT count(*) FROM availability_slots) AS slots,
       (SELECT count(*) FROM appointments) AS appointments,
       pg_size_pretty(pg_database_size(current_database())) AS database_size;
