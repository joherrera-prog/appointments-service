# Appointment Scheduler — Relational Model

This design maps the Java records `Professional`, `AvailabilitySlot`, `Client` and
`Appointment` to PostgreSQL. It also proposes an optional public profile for each
professional.

## Entity-relationship diagram

```mermaid
erDiagram
    PROFESSIONALS ||--o| PROFESSIONAL_PROFILES : has
    PROFESSIONALS ||--o{ AVAILABILITY_SLOTS : publishes
    CLIENTS ||--o{ APPOINTMENTS : books
    AVAILABILITY_SLOTS ||--o{ APPOINTMENTS : receives

    PROFESSIONALS {
        uuid id PK
        text name
        text time_zone
    }

    PROFESSIONAL_PROFILES {
        uuid professional_id PK, FK
        text bio
    }

    AVAILABILITY_SLOTS {
        uuid id PK
        uuid professional_id FK
        timestamptz starts_at
        boolean published
    }

    CLIENTS {
        uuid id PK
        text name
        text email
    }

    APPOINTMENTS {
        uuid id PK
        text booking_code UK
        uuid client_id FK
        uuid slot_id FK
        text status
    }
```

`PK` identifies a row, `FK` references a row in another table, and `UK` marks a
unique key. The symbols `||`, `o|` and `o{` mean exactly one, zero or one, and
zero or more, respectively.

## Relationships

| Cardinality | Tables | Business rule |
| --- | --- | --- |
| One-to-one (optional) | Professionals and profiles | A professional can have one public bio. Each profile belongs to exactly one professional. |
| One-to-many | Professionals and slots | A professional can publish many slots. Each slot belongs to one professional. |
| One-to-many | Clients and appointments | A client can book many appointments. Each appointment belongs to one client. |
| One-to-many | Slots and appointments | A slot can accumulate cancelled appointments and have at most one confirmed appointment. |
| Many-to-many | Clients and slots through appointments | A client can book several slots. Over time, different clients can book the same slot after cancellations. |

The proposed `professional_profiles` table uses `professional_id` as both its
primary key and a foreign key to `professionals.id`. This lets a professional
register first and add a bio later. The primary key prevents a second profile
for the same professional.

Each appointment links `clients.id` to `availability_slots.id` through
`client_id` and `slot_id`. The slot's `professional_id` identifies the
professional who owns the appointment.

## PostgreSQL constraints

- All columns are required. Names, email addresses, booking codes and profile
  bios must contain at least one non-whitespace character.
- A unique constraint on `availability_slots (professional_id, starts_at)`
  prevents duplicate slots for the same professional at the same instant.
- Each `booking_code` is unique, including codes on cancelled appointments.
- A check constraint limits `status` to `CONFIRMED` or `CANCELLED`.
- A partial unique index on `appointments (slot_id)` applies only to rows where
  `status = 'CONFIRMED'`. This prevents double booking while preserving cancelled
  appointments.

## Scheduling rules

- Slots start on the hour in the professional's time zone and last one hour.
  `starts_at` stores the instant. `time_zone` stores the Java `ZoneId`, such as
  `America/Mexico_City`, for local display. The application calculates the end time.
- Clients can book a slot only if it is published, in the future and free of
  confirmed appointments.
- Withdrawing a slot sets `published` to `false` and preserves its history.
  Republishing the same slot reuses its ID.
- Rescheduling a confirmed appointment changes its `slot_id` to an available
  slot owned by the same professional. Its ID and booking code stay the same.
- Cancellation changes the status to `CANCELLED`. Only the professional who owns
  the slot can permanently delete a cancelled appointment.

## Example of a rebooked slot

Ana books Friday at 10:00 and then cancels. Luis books the same slot while it
is still published and in the future. The example uses short labels for UUIDs.

| Appointment ID | Booking code | Client ID | Slot ID | Status |
| --- | --- | --- | --- | --- |
| A1 | BK-101 | Ana | S1 | CANCELLED |
| A2 | BK-102 | Luis | S1 | CONFIRMED |

Both rows reference `S1`. Only Luis's appointment occupies the slot. The partial
unique index prevents a second confirmed appointment for `S1`.
