# RDBMS notes: transactions, isolation levels and indexes

Findings for the M4 RDBMS practical task ([#35](https://github.com/joherrera-prog/appointments-service/issues/35)).
The cases come from the Appointment Scheduler domain and run on the JDBC layer from
[#33](https://github.com/joherrera-prog/appointments-service/pull/33) and
[#34](https://github.com/joherrera-prog/appointments-service/pull/34).

## Why this matters for this application

The services protect their rules with `synchronized` blocks, for example "a slot with a
confirmed appointment cannot be withdrawn". Those locks only exist inside one JVM. With
PostgreSQL, two application instances share the data but not the locks, and every
repository call runs in its own auto-commit transaction. The database has to enforce
these rules itself.

`JdbcExecutor.inTransaction(work)` and `inTransaction(isolationLevel, work)` run several
statements on one connection with auto-commit off. They commit if the work returns and roll
back if it throws, then give the connection back to the pool with its original auto-commit
and isolation settings. `DataAccessException.sqlState()` exposes the error code, for
example `40001`, so a caller can decide whether to retry.

## 1. Consistency (C in ACID)

**Case.** A professional withdraws a slot and cancels its confirmed appointment. That takes
two statements: `UPDATE availability_slots SET published = FALSE` and then
`UPDATE appointments SET status = 'CANCELLED'`. The rule being protected is that a withdrawn
slot never keeps a confirmed appointment.

**Demonstration.** `TransactionConsistencyTest` throws an exception between the two
statements, to stand in for a crash, a lost connection or a bug. It runs on H2 and on
PostgreSQL.

| Run | Slot after the failure | Appointment | Rule broken? |
|---|---|---|---|
| Auto-commit (no transaction) | withdrawn | CONFIRMED | **yes**: step 1 was already permanent |
| Transaction, failure | published | CONFIRMED | no: both steps rolled back |
| Transaction, success | withdrawn | CANCELLED | no: both steps committed |

A transaction makes the two statements atomic, and atomicity is what keeps the data
consistent with the domain rule. The database only enforces the rules it knows about
(PK, FK, UNIQUE, CHECK). Rules that span several rows or tables depend on the application
grouping its statements correctly.

## 2. Isolation levels

**Case.** A client books a slot while its professional withdraws it, on two connections.
Each operation checks a rule and then writes:

- book: reads "slot is published, no confirmed appointment", then **inserts** an appointment
- withdraw: reads "no confirmed appointment", then **updates** the slot

Each transaction writes a row the other one only read. Neither sees the other's
uncommitted write, so both checks pass. This anomaly is called **write skew**.
`IsolationLevelTest` uses a `CyclicBarrier` so that both checks finish before either write,
which makes the race repeatable. It passed 10 runs out of 10.

| Isolation level | Outcome | Rule broken? |
|---|---|---|
| `READ COMMITTED` (PostgreSQL default) | both commit | **yes**: withdrawn slot with a confirmed appointment |
| `REPEATABLE READ` | both commit | **yes** |
| `SERIALIZABLE` | one fails with SQLState `40001` (serialization failure) | no |

Why `REPEATABLE READ` is not enough: PostgreSQL implements it as snapshot isolation. It
prevents dirty reads, non-repeatable reads, phantoms and lost updates of **the same row**,
but here the two transactions write different rows (`appointments` and
`availability_slots`), so there is no write–write conflict to detect. `SERIALIZABLE` uses
Serializable Snapshot Isolation (SSI). It tracks what each transaction read, sees the cycle
"book read what withdraw wrote, and withdraw read what book wrote", and aborts one of them.

Consequences and alternatives:

- With `SERIALIZABLE`, the application must **retry** transactions that fail with `40001`.
  Every transaction that touches the same data must use the same level, or the protection
  does not apply.
- An alternative is to keep `READ COMMITTED` and take an explicit row lock: both
  operations start with `SELECT ... FROM availability_slots WHERE id = ? FOR UPDATE`.
  The second transaction then waits for the first one and re-checks against committed
  data. It avoids retries, but every operation has to remember to take the lock.
- The rule "only one confirmed appointment per slot" is already enforced by the partial
  unique index `one_confirmed_appointment_per_slot`. When a rule fits in a constraint, the
  constraint is the simplest and safest option.

## 3. Index on a single column

**Data set** (`db/perf/populate.sql`, in a separate `appointments_perf` database):
2,000 professionals, 200,000 clients, 2,000,000 slots and 2,000,000 appointments
(about 10 per client, 90% confirmed). The database grows to about 800 MB. The load took
1 minute in a throwaway container and 1 min 40 s in the Compose container, where
`db/schema.sql` already had the new `appointments_client_id` index. Inserting the 2,000,000
appointments took 42.5 s without that index and 68 s with it. That is the write cost of an
index: each insert also updates the B-tree.

**Case.** A client's appointments with their slot times (the "my appointments" use
case). PostgreSQL indexes primary keys and UNIQUE constraints automatically, but **not
foreign keys**, so `appointments.client_id` had no index.

`db/perf/single-column-index.sql`, second (warm) run of each query, on PostgreSQL 17 in
Docker on an Apple Silicon Mac. There are two runs: a throwaway container and the
project's Compose container.

| | Plan on `appointments` | Buffers | Execution time |
|---|---|---|---|
| Without index | Parallel Seq Scan, 2 workers, about 2,000,000 rows filtered out | about 24,700 | **32.6–32.7 ms** |
| With `appointments (client_id)` | Bitmap Index Scan, 9 rows | 40 | **0.04–0.09 ms** |

The index costs 19 MB and about 0.4 s to build. Every insert or update of `client_id`
also has to maintain it. In this case it is clearly worth it: the query reads about 600
times fewer pages and runs 350 to 800 times faster. Even on the second run, the sequential
scan still reads most pages from outside PostgreSQL's cache. The table is 193 MB,
`shared_buffers` is 128 MB, and large sequential scans use a small ring buffer, so they do
not flush the cache.

**Decision.** `db/schema.sql` now creates `appointments_client_id`. An existing database
needs the same `CREATE INDEX` run once.

## 4. Compound (multi-column) index

**Case.** `UNIQUE (professional_id, starts_at)` on `availability_slots` already created a
compound B-tree index, ordered by `professional_id` and then by `starts_at` within each
professional. It acts like a phone book sorted by last name and then first name.

`db/perf/compound-index.sql`. The ranges cover warm and cold runs in both containers:

| Query | Columns used | Plan | Time | Baseline without index scans |
|---|---|---|---|---|
| A. A professional's week | both: equality + range | Bitmap Index Scan, `Index Cond` on both columns | **0.39–1.0 ms** | 34–36 ms (Parallel Seq Scan) |
| B. All of a professional's slots | leading column only | Bitmap Index Scan, `Index Cond` on `professional_id` | **1.5–4.8 ms** | 31 ms |
| C. Every professional at one hour | second column only | **Parallel Seq Scan**, index not used | **33–43 ms** | n/a |
| D. Case C with its own index on `(starts_at)` | `starts_at` | Index Scan | **0.28–0.30 ms** | n/a |

Observations:

- The index serves any **leftmost prefix** of its columns: both columns (A) or
  `professional_id` alone (B). A uses the index best: equality on the first column and a
  range on the second read only the 168 matching entries.
- B returns 1,000 rows and reads about 1,000 heap pages, because one professional's slots
  are spread across the table. The index finds them quickly, but the table still has to be
  read for every row.
- C cannot use the index. Without `professional_id`, matching entries are spread across
  all 2,000 professional groups, so PostgreSQL 17 reads the whole table. PostgreSQL 18 adds
  B-tree *skip scan*, which can help when the leading column has few distinct values. With
  2,000 professionals a dedicated index is still the better option.
- Column order is a design decision. Put equality columns first and the range or sort
  column last, and choose the order from the queries the application actually runs.
- D was dropped after the measurement. The application lists public availability by
  loading every slot and filtering in Java, so the index would not help it yet. Moving
  that filter into SQL (`WHERE published AND starts_at > now() ORDER BY starts_at`) is
  when an index on `starts_at` should be reconsidered.

## Reproduce

Transactions and isolation, with the variables from the README loaded:

```bash
./mvnw -Dtest='TransactionConsistencyTest,IsolationLevelTest' test
```

Indexes, in a separate database inside the Compose container:

```bash
set -a; source .env; set +a
docker exec appointments-postgres createdb -U "$POSTGRES_USER" appointments_perf
docker exec -i appointments-postgres psql -U "$POSTGRES_USER" -d appointments_perf < db/schema.sql
docker exec -i appointments-postgres psql -U "$POSTGRES_USER" -d appointments_perf < db/perf/populate.sql
docker exec -i appointments-postgres psql -U "$POSTGRES_USER" -d appointments_perf < db/perf/single-column-index.sql
docker exec -i appointments-postgres psql -U "$POSTGRES_USER" -d appointments_perf < db/perf/compound-index.sql
```

Remove it afterwards with `docker exec appointments-postgres dropdb -U "$POSTGRES_USER" appointments_perf`.

## Follow-ups

- Make the real `book`, `reschedule`, `cancel` and `withdraw` operations transactional in
  the JDBC storage, using `SERIALIZABLE` with retries or `SELECT ... FOR UPDATE`.
- Move per-client and public-availability filters from Java into SQL, so the indexes can
  be used.
- Review the other foreign keys (`availability_slots.professional_id` is already covered by
  the compound index; `appointments.slot_id` only by the partial index on confirmed rows).
