-- H2 test schema mirroring db/schema.sql.
-- H2 lacks regex CHECK constraints and partial indexes, so those stay Postgres-only.
CREATE TABLE IF NOT EXISTS professionals (
    id UUID PRIMARY KEY,
    name VARCHAR NOT NULL,
    time_zone VARCHAR NOT NULL
);

CREATE TABLE IF NOT EXISTS clients (
    id UUID PRIMARY KEY,
    name VARCHAR NOT NULL,
    email VARCHAR NOT NULL
);

CREATE TABLE IF NOT EXISTS availability_slots (
    id UUID PRIMARY KEY,
    professional_id UUID NOT NULL REFERENCES professionals (id),
    starts_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published BOOLEAN NOT NULL,
    CONSTRAINT unique_professional_start UNIQUE (professional_id, starts_at)
);

CREATE TABLE IF NOT EXISTS appointments (
    id UUID PRIMARY KEY,
    booking_code VARCHAR NOT NULL UNIQUE,
    client_id UUID NOT NULL REFERENCES clients (id),
    slot_id UUID NOT NULL REFERENCES availability_slots (id),
    status VARCHAR NOT NULL CHECK (status IN ('CONFIRMED', 'CANCELLED'))
);
