-- Appointment Scheduler | PostgreSQL 17
-- Run the entire script as one transaction.
BEGIN;

CREATE TABLE IF NOT EXISTS professionals (
                                             id UUID PRIMARY KEY,
                                             name TEXT NOT NULL CHECK (name ~ '[^[:space:]]'),
                                             time_zone TEXT NOT NULL CHECK (time_zone ~ '[^[:space:]]')
);

-- A shared primary key allows at most one profile per professional.
CREATE TABLE IF NOT EXISTS professional_profiles (
                                                     professional_id UUID PRIMARY KEY REFERENCES professionals (id),
                                                     bio TEXT NOT NULL CHECK (bio ~ '[^[:space:]]')
);

CREATE TABLE IF NOT EXISTS clients (
                                       id UUID PRIMARY KEY,
                                       name TEXT NOT NULL CHECK (name ~ '[^[:space:]]'),
                                       email TEXT NOT NULL CHECK (email ~ '[^[:space:]]')
);

-- Different professionals can offer the same start time.
CREATE TABLE IF NOT EXISTS availability_slots (
                                                  id UUID PRIMARY KEY,
                                                  professional_id UUID NOT NULL REFERENCES professionals (id),
                                                  starts_at TIMESTAMPTZ NOT NULL,
                                                  published BOOLEAN NOT NULL,
                                                  CONSTRAINT unique_professional_start UNIQUE (professional_id, starts_at)
);

CREATE TABLE IF NOT EXISTS appointments (
                                            id UUID PRIMARY KEY,
                                            booking_code TEXT NOT NULL UNIQUE CHECK (booking_code ~ '[^[:space:]]'),
                                            client_id UUID NOT NULL REFERENCES clients (id),
                                            slot_id UUID NOT NULL REFERENCES availability_slots (id),
                                            status TEXT NOT NULL CHECK (status IN ('CONFIRMED', 'CANCELLED'))
);

-- Cancelled appointments keep their history and release the slot for rebooking.
CREATE UNIQUE INDEX IF NOT EXISTS one_confirmed_appointment_per_slot
    ON appointments (slot_id)
    WHERE status = 'CONFIRMED';

-- PostgreSQL does not index foreign keys; "my appointments" filters by client.
CREATE INDEX IF NOT EXISTS appointments_client_id
    ON appointments (client_id);

COMMIT;
