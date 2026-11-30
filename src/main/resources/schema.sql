-- Create the table if it does not already exist.
CREATE TABLE IF NOT EXISTS professionals (
                                             id TEXT NOT NULL PRIMARY KEY,
                                             name TEXT NOT NULL,
                                             time_zone TEXT NOT NULL
);

-- Store each professional's availability slots.
CREATE TABLE IF NOT EXISTS availability_slots (
                                                  id TEXT NOT NULL PRIMARY KEY,
                                                  professional_id TEXT NOT NULL,
                                                  start_utc TEXT NOT NULL,
                                                  time_zone TEXT NOT NULL,
                                                  published INTEGER NOT NULL CHECK (published IN (0, 1)),

    FOREIGN KEY (professional_id) REFERENCES professionals(id),

    UNIQUE (professional_id, start_utc)
    );