-- Domain SQL queries for Appointment Scheduler (Module 4 -> Querying Data with SQL).
-- Requires db/schema.sql and db/seed.sql. Expected results assume only the seed data
-- and a current date before 2027-01-11.
-- Literal values stand in for the parameters the application will bind with JDBC.

-- =====================================================================
-- Read-only queries
-- =====================================================================

-- US01: future published slots without a confirmed appointment.
-- Expected: Ana Lopez 2027-01-11 11:00, Ben Carter 2027-01-12 09:00 (local times).
SELECT s.id,
       p.name                               AS professional,
       s.starts_at AT TIME ZONE p.time_zone AS local_start,
       p.time_zone
FROM availability_slots s
         JOIN professionals p ON p.id = s.professional_id
WHERE s.published
  AND s.starts_at > now()
  AND NOT EXISTS (SELECT 1
                  FROM appointments a
                  WHERE a.slot_id = s.id
                    AND a.status = 'CONFIRMED')
ORDER BY s.starts_at, s.id;

-- D03 / US03: a client's appointments joined with the professional name and local start time.
-- Expected for Maria Garcia: BK-0004 (Ben Carter) first, then BK-0001 (Ana Lopez).
-- Both start at 09:00 local time, but 09:00 in New York happens one hour earlier.
SELECT a.booking_code,
       a.status,
       p.name                               AS professional,
       s.starts_at AT TIME ZONE p.time_zone AS local_start,
       p.time_zone
FROM appointments a
         JOIN availability_slots s ON s.id = a.slot_id
         JOIN professionals p ON p.id = s.professional_id
WHERE a.client_id = '20000000-0000-0000-0000-000000000001'
ORDER BY s.starts_at, a.booking_code;

-- D02 / US08: professional calendar with optional filters, sorting and pagination.
-- A NULL filter means "do not filter". Change the values in params to try other cases.
-- Expected page 1 (offset 0): BK-0001, BK-0002. Page 2 (offset 2): BK-0003.
-- BK-0002 and BK-0003 share a start time; booking_code breaks the tie so pages are stable.
WITH params
         AS (SELECT '10000000-0000-0000-0000-000000000001'::uuid AS professional_id,
                    DATE '2027-01-11'                            AS local_date,     -- NULL = any date
                    NULL::text                                   AS status,         -- NULL, 'CONFIRMED' or 'CANCELLED'
                    'ASC'::text                                  AS sort_direction, -- 'ASC' or 'DESC'
                    2                                            AS page_size,
                    0                                            AS page_offset) -- (page - 1) * page_size
SELECT a.booking_code,
       a.status,
       c.name                                AS client,
       s.starts_at AT TIME ZONE pr.time_zone AS local_start
FROM params p
         JOIN availability_slots s ON s.professional_id = p.professional_id
         JOIN professionals pr ON pr.id = s.professional_id
         JOIN appointments a ON a.slot_id = s.id
         JOIN clients c ON c.id = a.client_id
WHERE (p.local_date IS NULL OR
       (s.starts_at AT TIME ZONE pr.time_zone)::date = p.local_date)
  AND (p.status IS NULL OR a.status = p.status)
ORDER BY CASE WHEN p.sort_direction = 'ASC' THEN s.starts_at END,
         CASE WHEN p.sort_direction = 'DESC' THEN s.starts_at END DESC,
         a.booking_code
LIMIT (SELECT page_size FROM params) OFFSET (SELECT page_offset FROM params);

-- D04 statistics: slots and appointments per professional, including professionals without slots.
-- COUNT(DISTINCT s.id) stops a slot with two appointments from being counted twice (join fan-out).
-- Expected: Ana Lopez 5 | 4 | 3 | 1, Ben Carter 2 | 2 | 1 | 1, Carla Ruiz 0 | 0 | 0 | 0.
SELECT p.name,
       COUNT(DISTINCT s.id)                              AS total_slots,
       COUNT(DISTINCT s.id) FILTER (WHERE s.published)   AS published_slots,
       COUNT(a.id) FILTER (WHERE a.status = 'CONFIRMED') AS confirmed,
       COUNT(a.id) FILTER (WHERE a.status = 'CANCELLED') AS cancelled
FROM professionals p
         LEFT JOIN availability_slots s ON s.professional_id = p.id
         LEFT JOIN appointments a ON a.slot_id = s.id
GROUP BY p.id, p.name
ORDER BY p.name;

-- D04 top: top 2 professionals by confirmed appointments; ties share a ranking.
-- Expected: 1 Ana Lopez 3, 2 Ben Carter 1.
SELECT ranking, name, confirmed
FROM (SELECT p.name,
             COUNT(a.id)                             AS confirmed,
             RANK() OVER (ORDER BY COUNT(a.id) DESC) AS ranking
      FROM professionals p
               LEFT JOIN availability_slots s ON s.professional_id = p.id
               LEFT JOIN appointments a
                         ON a.slot_id = s.id AND a.status = 'CONFIRMED'
      GROUP BY p.id, p.name) AS ranked
WHERE ranking <= 2
ORDER BY ranking, name;

-- =====================================================================
-- Write queries: run as one transaction and roll back, so the seed data stays intact.
-- Each statement prints its affected rows with RETURNING.
-- =====================================================================

BEGIN;

-- D01: full CRUD on clients.
INSERT INTO clients (id, name, email)
VALUES ('20000000-0000-0000-0000-000000000099', 'Test Client',
        'test@example.com')
RETURNING *;

SELECT id, name, email
FROM clients
WHERE id = '20000000-0000-0000-0000-000000000099';

UPDATE clients
SET email = 'test.client@example.com'
WHERE id = '20000000-0000-0000-0000-000000000099'
RETURNING *;

-- Deleting a client with appointments fails: the foreign key from appointments rejects it.
DELETE
FROM clients
WHERE id = '20000000-0000-0000-0000-000000000099'
RETURNING id;

-- US06: Ben publishes a future slot on an exact hour.
-- The unique constraint unique_professional_start rejects the same start twice.
INSERT INTO availability_slots (id, professional_id, starts_at, published)
SELECT v.id, v.professional_id, v.starts_at, TRUE
FROM (VALUES ('30000000-0000-0000-0000-000000000008'::uuid,
              '10000000-0000-0000-0000-000000000002'::uuid,
              TIMESTAMPTZ '2027-01-12 10:00:00-05')) AS v (id, professional_id, starts_at)
WHERE date_trunc('hour', v.starts_at) = v.starts_at
  AND v.starts_at > now()
RETURNING id, starts_at;

-- US04: move Maria's BK-0001 from Ana 09:00 to Ana 11:00.
-- The target must belong to the same professional, be published, future and free.
-- The appointment keeps its id and booking code.
UPDATE appointments a
SET slot_id = '30000000-0000-0000-0000-000000000003'
WHERE a.id = '40000000-0000-0000-0000-000000000001'
  AND a.status = 'CONFIRMED'
  AND EXISTS (SELECT 1
              FROM availability_slots cur
                       JOIN availability_slots tgt
                            ON tgt.professional_id = cur.professional_id
              WHERE cur.id = a.slot_id
                AND tgt.id = '30000000-0000-0000-0000-000000000003'
                AND tgt.published
                AND tgt.starts_at > now())
  AND NOT EXISTS (SELECT 1
                  FROM appointments other
                  WHERE other.slot_id = '30000000-0000-0000-0000-000000000003'
                    AND other.status = 'CONFIRMED')
RETURNING a.id, a.booking_code, a.slot_id;

-- US02: Luis books the slot released above (Ana 09:00) and is confirmed immediately.
-- Running it again inserts 0 rows. Under concurrency, the partial unique index
-- one_confirmed_appointment_per_slot is the last guard against double booking.
INSERT INTO appointments (id, booking_code, client_id, slot_id, status)
SELECT '40000000-0000-0000-0000-000000000007',
       'BK-0007',
       '20000000-0000-0000-0000-000000000002',
       s.id,
       'CONFIRMED'
FROM availability_slots s
WHERE s.id = '30000000-0000-0000-0000-000000000001'
  AND s.published
  AND s.starts_at > now()
  AND NOT EXISTS (SELECT 1
                  FROM appointments a
                  WHERE a.slot_id = s.id
                    AND a.status = 'CONFIRMED')
RETURNING booking_code, status;

-- US05: Sofia cancels her own BK-0003. The row stays as history.
-- With another client_id the update affects 0 rows: only the owner can cancel.
UPDATE appointments
SET status = 'CANCELLED'
WHERE id = '40000000-0000-0000-0000-000000000003'
  AND client_id = '20000000-0000-0000-0000-000000000003'
  AND status = 'CONFIRMED'
RETURNING booking_code, status;

-- US07: Ben withdraws his free slot. The row is kept, only unpublished.
UPDATE availability_slots s
SET published = FALSE
WHERE s.id = '30000000-0000-0000-0000-000000000008'
  AND s.professional_id = '10000000-0000-0000-0000-000000000002'
  AND s.published
  AND NOT EXISTS (SELECT 1
                  FROM appointments a
                  WHERE a.slot_id = s.id
                    AND a.status = 'CONFIRMED')
RETURNING s.id, s.published;

-- US09: Ben cancels BK-0004 from his calendar. Ownership comes from the slot.
UPDATE appointments a
SET status = 'CANCELLED'
FROM availability_slots s
WHERE s.id = a.slot_id
  AND a.id = '40000000-0000-0000-0000-000000000004'
  AND s.professional_id = '10000000-0000-0000-0000-000000000002'
  AND a.status = 'CONFIRMED'
RETURNING a.booking_code, a.status;

-- US10: Ben deletes his cancelled BK-0006. Confirmed appointments are never deleted.
DELETE
FROM appointments a
    USING availability_slots s
WHERE s.id = a.slot_id
  AND a.id = '40000000-0000-0000-0000-000000000006'
  AND s.professional_id = '10000000-0000-0000-0000-000000000002'
  AND a.status = 'CANCELLED'
RETURNING a.booking_code;

ROLLBACK;
