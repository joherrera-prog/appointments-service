# SQL Notes — Module 4: Querying Data with SQL

What I learned while writing the domain queries in `db/queries.sql`.

## Running the scripts

```bash
docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < db/seed.sql
docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -P pager=off -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < db/queries.sql
```

- `ON_ERROR_STOP=1` stops the script at the first error instead of continuing silently.
- The seed is idempotent (`ON CONFLICT DO NOTHING`) and uses fixed UUIDs, so results are reproducible.
- Write queries run inside `BEGIN … ROLLBACK`: they show their effect with `RETURNING` and leave the data unchanged.

## Business rules in SQL

- **Guarded writes.** Rules live in the `WHERE` clause: only the owner can cancel, only free, published, future slots can be booked. When a rule fails, the statement affects 0 rows. The application reads the row count and reports the rejection.
- **Constraints are the last guard.** `NOT EXISTS` checks are not enough under concurrency. The partial unique index `one_confirmed_appointment_per_slot` guarantees at most one confirmed appointment per slot, and `unique_professional_start` blocks duplicate slots.
- **Soft rules vs. hard deletes.** Withdrawing a slot sets `published = FALSE`, and cancelling sets `status = 'CANCELLED'`. History is kept. Only cancelled appointments can be deleted.

## Query techniques

- **Optional filters:** `(:param IS NULL OR column = :param)`. One query covers every filter combination.
- **Pagination:** `LIMIT` / `OFFSET` with a unique tie-breaker (`booking_code`). Without it, rows with the same `starts_at` can move between pages. Keyset pagination scales better for deep pages.
- **Dynamic sorting:** column names cannot be bound as parameters. Use `CASE` in `ORDER BY`, or whitelist the column in Java.
- **Time zones:** `starts_at` is `TIMESTAMPTZ` (an instant). `AT TIME ZONE p.time_zone` converts it to the professional's local time. 09:00 in New York happens before 09:00 in Mexico City.
- **Join fan-out:** joining slots to appointments duplicates a slot that has two appointments. `COUNT(DISTINCT s.id)` counts each slot once.
- **`LEFT JOIN` for zeros:** professionals without slots still appear with 0.
- **`FILTER (WHERE …)`:** several conditional counts in a single pass.
- **Ties:** `RANK()` gives 1, 2, 2, 4; `DENSE_RANK()` gives 1, 2, 2, 3; `ROW_NUMBER()` gives 1, 2, 3, 4. `WHERE ranking <= 2` keeps every tied row, while `LIMIT 2` drops one arbitrarily.

## Use case coverage

| Use case | Query |
|---|---|
| US01 available slots | `NOT EXISTS` confirmed appointment, published, future |
| US02 book | `INSERT … SELECT` guarded + partial unique index |
| US03 client appointments | D03 join with professional and local time |
| US04 reschedule | `UPDATE` keeps id and booking code; same professional |
| US05 client cancel | `UPDATE` filtered by owner and status |
| US06 publish | `INSERT` on an exact hour; unique start per professional |
| US07 withdraw | `UPDATE published = FALSE` if no confirmed appointment |
| US08 professional calendar | D02 filters, sorting and pagination |
| US09 professional cancel | `UPDATE … FROM` slots to check ownership |
| US10 delete cancelled | `DELETE … USING` slots, only `CANCELLED` |


