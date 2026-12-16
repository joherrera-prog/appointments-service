-- Development seed data for the domain SQL queries (Module 4 -> Querying Data with SQL).
-- Fixed UUIDs keep the expected results in db/queries.sql reproducible.
-- UUID prefix per table: 1 professionals, 2 clients, 3 slots, 4 appointments.
-- Load it manually; it is not mounted in docker-entrypoint-initdb.d.
-- Re-running is safe: rows that already exist are skipped.

BEGIN;

INSERT INTO professionals (id, name, time_zone)
VALUES ('10000000-0000-0000-0000-000000000001', 'Ana Lopez',
        'America/Mexico_City'),
       ('10000000-0000-0000-0000-000000000002', 'Ben Carter',
        'America/New_York'),
       ('10000000-0000-0000-0000-000000000003', 'Carla Ruiz', 'Europe/Madrid')
ON CONFLICT DO NOTHING;

-- One-to-one relationship: only Ana has a profile.
INSERT INTO professional_profiles (professional_id, bio)
VALUES ('10000000-0000-0000-0000-000000000001',
        'General practitioner with ten years of experience.')
ON CONFLICT DO NOTHING;

INSERT INTO clients (id, name, email)
VALUES ('20000000-0000-0000-0000-000000000001', 'Maria Garcia',
        'maria@example.com'),
       ('20000000-0000-0000-0000-000000000002', 'Luis Torres',
        'luis@example.com'),
       ('20000000-0000-0000-0000-000000000003', 'Sofia Rossi',
        'sofia@example.com')
ON CONFLICT DO NOTHING;

-- In January, Mexico City is UTC-06:00 and New York is UTC-05:00.
INSERT INTO availability_slots (id, professional_id, starts_at, published)
VALUES ('30000000-0000-0000-0000-000000000001',
        '10000000-0000-0000-0000-000000000001', '2027-01-11 09:00:00-06', TRUE),
       ('30000000-0000-0000-0000-000000000002',
        '10000000-0000-0000-0000-000000000001', '2027-01-11 10:00:00-06', TRUE),
       ('30000000-0000-0000-0000-000000000003',
        '10000000-0000-0000-0000-000000000001', '2027-01-11 11:00:00-06', TRUE),
       ('30000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000001', '2027-01-11 12:00:00-06',
        FALSE), -- withdrawn
       ('30000000-0000-0000-0000-000000000005',
        '10000000-0000-0000-0000-000000000001', '2026-01-05 09:00:00-06',
        TRUE),  -- past
       ('30000000-0000-0000-0000-000000000006',
        '10000000-0000-0000-0000-000000000002', '2027-01-11 09:00:00-05', TRUE),
       ('30000000-0000-0000-0000-000000000007',
        '10000000-0000-0000-0000-000000000002', '2027-01-12 09:00:00-05', TRUE)
ON CONFLICT DO NOTHING;

INSERT INTO appointments (id, booking_code, client_id, slot_id, status)
VALUES ('40000000-0000-0000-0000-000000000001', 'BK-0001',
        '20000000-0000-0000-0000-000000000001',
        '30000000-0000-0000-0000-000000000001', 'CONFIRMED'),
       ('40000000-0000-0000-0000-000000000002', 'BK-0002',
        '20000000-0000-0000-0000-000000000002',
        '30000000-0000-0000-0000-000000000002', 'CANCELLED'),
       ('40000000-0000-0000-0000-000000000003', 'BK-0003',
        '20000000-0000-0000-0000-000000000003',
        '30000000-0000-0000-0000-000000000002',
        'CONFIRMED'),                                         -- rebooked after cancellation
       ('40000000-0000-0000-0000-000000000004', 'BK-0004',
        '20000000-0000-0000-0000-000000000001',
        '30000000-0000-0000-0000-000000000006', 'CONFIRMED'),
       ('40000000-0000-0000-0000-000000000005', 'BK-0005',
        '20000000-0000-0000-0000-000000000002',
        '30000000-0000-0000-0000-000000000005', 'CONFIRMED'), -- past
       ('40000000-0000-0000-0000-000000000006', 'BK-0006',
        '20000000-0000-0000-0000-000000000003',
        '30000000-0000-0000-0000-000000000007', 'CANCELLED')
ON CONFLICT DO NOTHING;

COMMIT;
