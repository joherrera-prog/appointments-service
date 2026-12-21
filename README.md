# Appointment Scheduler

Appointment scheduling application for independent professionals. The first use
case is a tattoo artist's calendar: publish one-hour slots and let registered
clients book them with automatic confirmation.

This individual capstone currently implements Module 3 (Software Design / OOD)
with Java 21, a layered design, in-memory repositories and a picocli terminal UI.

## Implemented functionality

- Register clients and professionals and retrieve them by ID.
- Publish future one-hour slots in the professional's own calendar (US06).
- Withdraw an owned slot without a confirmed appointment, retaining its record
  and appointment history (US07).
- List future, published, unoccupied slots in chronological order (US01).
- Book a slot with automatic confirmation and unique ID/booking code (US02).
- List a client's confirmed and cancelled appointments, including historical
  records, with professional details and local start/end times (US03).
- Reschedule a confirmed appointment to another available slot for the same
  professional while preserving appointment identity and booking code (US04).
- Cancel a client's own appointment without deleting its record, release eligible
  slots and safely handle repeated cancellation (US05).
- View a professional's appointment calendar with optional local-date and status
  filters, client details and chronological ordering (US08).
- Cancel an appointment from its professional's calendar while retaining identity
  and history and allowing withdrawal of the released slot (US09).
- Delete only cancelled appointments in the professional's own calendar, removing
  both lookup indexes while preserving clients, professionals and slots (US10).
- Reject invalid or duplicate publications and invalid or occupied bookings.
- Coordinate simultaneous operations through shared repository locks.
- Run multiple commands in one interactive session using shared in-memory data.
- Verify domain, repository, service and terminal behavior with automated tests.

## Requirements

- JDK 21.
- Internet access for the first Maven/dependency download.
- Bash for `run.sh` (macOS/Linux or a compatible environment).

Set `JAVA_HOME` to the JDK 21 installation before invoking Maven. On this
project's development Mac, the installation is:

```bash
export JAVA_HOME="$HOME/.sdkman/candidates/java/21.0.4-tem"
export PATH="$JAVA_HOME/bin:$PATH"
```

The Maven Wrapper downloads Maven 3.10.0 when needed.

## Local PostgreSQL setup (Module 4)

Docker Compose runs PostgreSQL 17 on your computer for the database exercises.
You can connect to it from IntelliJ IDEA Ultimate and run SQL queries. The
Module 3 terminal application still stores its appointments in memory.

### Start PostgreSQL

1. Start Docker Desktop and wait for the engine to finish starting.

2. In the project root, next to `compose.yaml`, create a file named `.env`.
   For a new database, choose a local password and replace the placeholder
   below before the first startup. Git ignores `.env` so the password stays
   out of the repository.

   ```dotenv
   POSTGRES_DB=appointments_db
   POSTGRES_USER=appointments_user
   POSTGRES_PASSWORD=replace_with_your_local_password
   POSTGRES_PORT=5432
   ```

3. From the project root, validate the Compose configuration. The `--quiet`
   option prints nothing when validation succeeds.

   ```bash
   docker compose config --quiet
   ```

4. Start the database service. The `-d` option runs it in the background so
   you can keep using the terminal. Docker downloads the image on the first run.

   ```bash
   docker compose up -d
   ```

5. Check the service status and port mapping.

   ```bash
   docker compose ps
   ```

   The `db` service should show `Up`. With the example settings, the `PORTS`
   column should show `127.0.0.1:5432->5432/tcp`. This lets an application on
   your computer reach PostgreSQL through port `5432`.

### Initialize and verify the schema

Compose mounts [db/schema.sql](db/schema.sql) as a read-only file at
`/docker-entrypoint-initdb.d/01-schema.sql`. When PostgreSQL starts with an
empty data directory, it runs the script inside a transaction. The script
creates five tables and a partial unique index that allows at most one
confirmed appointment per slot. See the [relational model](RELATIONAL_MODEL.md)
for the diagram and constraints.

After PostgreSQL reports that it is ready, list the tables in the public schema
using the example database and user above.

```bash
docker compose exec db psql -U appointments_user -d appointments_db -c "\dt public.*"
```

Expect `appointments`, `availability_slots`, `clients`, `professional_profiles`
and `professionals`.

PostgreSQL skips initialization when the volume already contains a database.
If the volume predates the schema, run the following command from the project
root to create missing tables and the index. The script uses `IF NOT EXISTS`
and leaves existing definitions in place. Changes to those definitions require
a migration.

```bash
docker compose exec -T db psql -v ON_ERROR_STOP=1 -U appointments_user -d appointments_db < db/schema.sql
```

To check persistence, record the appointment count, run `docker compose down` and then
`docker compose up -d`, and run the same query again. The counts should match if there
were no intervening changes.

```sql
SELECT COUNT(*) FROM appointments;
```

### Verify a fresh installation in a separate volume

Choose an unused Compose project name. The example uses
`appointments-schema-test` to give the test instance its own volume and
network. The one-off container uses its internal PostgreSQL port, so the
regular service can keep running.

```bash
docker compose -p appointments-schema-test run --rm -d --name appointments-postgres-test db
docker logs appointments-postgres-test
```

Wait for the log to show `01-schema.sql`, five `CREATE TABLE` messages,
`CREATE INDEX`, `COMMIT`, and the final server startup. Then check the table
list and confirm that the new instance contains zero appointments.

```bash
docker exec appointments-postgres-test psql -U appointments_user -d appointments_db -c "\dt public.*"
docker exec appointments-postgres-test psql -U appointments_user -d appointments_db -c "SELECT COUNT(*) FROM appointments;"
```

After verification, stop the temporary container. The `--rm` option removes it
on exit. The last two commands permanently remove the disposable test volume
and its network. Use these exact names only for the test resources created above.

```bash
docker stop appointments-postgres-test
docker volume rm appointments-schema-test_postgres_data
docker network rm appointments-schema-test_default
```

### Connect from IntelliJ IDEA Ultimate

Open **View → Tool Windows → Database**, click **+**, and select
**Data Source → PostgreSQL**. If IntelliJ shows **Driver: Not downloaded**,
click **Download**. The driver lets IntelliJ communicate with PostgreSQL.

| Field | Value |
| --- | --- |
| Name | `appointments-postgres` |
| Host | `127.0.0.1` |
| Port | `5432`, or the value you chose for `POSTGRES_PORT` |
| Database | `appointments_db`, or the value you chose for `POSTGRES_DB` |
| User | `appointments_user`, or the value you chose for `POSTGRES_USER` |
| Password | The password used when PostgreSQL first initialized this database |

Click **Test Connection**. After the test succeeds, click **OK** to save the
connection. Open its SQL console and run the following read-only query to
confirm which database and user IntelliJ is connected to:

```sql
SELECT current_database(), current_user;
```

With the example settings, the result is one row containing `appointments_db`
and `appointments_user`.

### Stop PostgreSQL and keep the data

To stop and remove the container while keeping the database in its named
volume, run:

```bash
docker compose down
```

The next `docker compose up -d` reuses the `postgres_data` volume. PostgreSQL
also keeps the database user's existing password in that volume. If you edit
`POSTGRES_PASSWORD` in `.env` after the first startup, use the existing
database password to connect. To set a new password for that user, change it
in PostgreSQL and update your local connection settings to match.

### Run the application on PostgreSQL

The CLI keeps records in memory by default. When `APPOINTMENTS_DB_URL` is set,
it stores them in PostgreSQL through the JDBC repositories instead, and the
interactive session prints `Storage: PostgreSQL`. Load the values from `.env`
into the current shell without printing them:

```bash
set -a; source .env; set +a
export APPOINTMENTS_DB_URL="jdbc:postgresql://127.0.0.1:${POSTGRES_PORT:-5432}/$POSTGRES_DB"
export APPOINTMENTS_DB_USER="$POSTGRES_USER"
export APPOINTMENTS_DB_PASSWORD="$POSTGRES_PASSWORD"
./run.sh
```

Connections come from a HikariCP pool that opens on first use and closes when
the command or session ends. Its maximum size defaults to 5; set
`APPOINTMENTS_DB_POOL_SIZE` (1–50) to change it.

Records now survive between runs. With the same variables set,
`./mvnw -Dtest=PostgresRepositoriesTest test` runs the JDBC repositories against
this database and deletes every row it creates; without them those tests are
skipped. Run `unset APPOINTMENTS_DB_URL` to return to in-memory storage.

### Transactions, isolation levels and indexes

`TransactionConsistencyTest` and `IsolationLevelTest` show what happens with and without
a transaction, and under each isolation level. `db/perf/` loads millions of rows into a
separate `appointments_perf` database and compares query plans with and without indexes.
Results and the commands to reproduce them are in [RDBMS_NOTES.md](RDBMS_NOTES.md).

## Build and verification

```bash
./mvnw clean verify
```

This compiles the project, runs the tests, packages the application and executes
Checkstyle, PMD and SpotBugs. The current suite contains 261 cases in 20 classes,
including parameterized cases. Tests use JUnit Jupiter and real in-memory
repositories; no running server or database is required.

For tests only:

```bash
./mvnw test
```

On Windows, use `mvnw.cmd` instead of `./mvnw`.

## Interactive terminal

Run from the project directory:

```bash
chmod +x run.sh
./run.sh
```

`chmod` is needed only if the executable permission is missing. The launcher
compiles changed files, obtains the runtime classpath from Maven and starts the
picocli entry point. It prefers the Java 21 SDKMAN installation above when found;
otherwise it uses the configured Java environment.

At the `appointments>` prompt, enter commands without the prompt text:

```text
help
professional register --name "Tattoo artist"
client register --name "Joe Herrera" --email joe@example.com
```

Copy the generated IDs. In the following commands, replace `PROFESSIONAL_ID`,
`CLIENT_ID`, and `SLOT_ID` with those actual values. Replace `START_WITH_OFFSET`
with a future start on the hour, such as `2026-12-03T10:00:00-06:00` when that
example is still in the future.

```text
professional show PROFESSIONAL_ID
client show CLIENT_ID
availability publish --professional PROFESSIONAL_ID --start START_WITH_OFFSET
availability list --professional PROFESSIONAL_ID
appointment book --client CLIENT_ID --professional PROFESSIONAL_ID --slot SLOT_ID
appointment list --client CLIENT_ID
availability list --professional PROFESSIONAL_ID
exit
```

`appointment list --client CLIENT_ID` includes both confirmed and cancelled
appointments belonging to that registered client. Results are ordered by start
instant, include the booking code and professional details, and display times in
the professional's currently configured zone. An empty result prints
`Appointments: 0`.

To reschedule, publish another future slot for the same professional before
exiting the interactive session. Replace `NEW_START_WITH_OFFSET` with its start,
`NEW_SLOT_ID` with the ID returned by publication and `APPOINTMENT_ID` with the
ID of the client's confirmed appointment:

```text
availability publish --professional PROFESSIONAL_ID --start NEW_START_WITH_OFFSET
appointment reschedule --client CLIENT_ID --appointment APPOINTMENT_ID --slot NEW_SLOT_ID
appointment list --client CLIENT_ID
availability list --professional PROFESSIONAL_ID
```

The appointment keeps its ID, booking code and confirmed status. A successful
move occupies the new slot and releases the previous one if it is still
published and future. A rejected move leaves the existing booking unchanged.
Selecting the currently booked slot again is rejected because it is occupied.

To cancel your appointment before exiting the session:

```text
appointment cancel --client CLIENT_ID --appointment APPOINTMENT_ID
appointment list --client CLIENT_ID
availability list --professional PROFESSIONAL_ID
```

Cancellation retains the appointment ID, booking code, client and slot. Its status
becomes `CANCELLED` and the slot becomes available only when still published and
future. Repeating cancellation is safe and leaves the cancelled record unchanged,
including when another client has booked the slot afterwards. It does not affect
the replacement booking. A different client cannot cancel the appointment.

To withdraw a slot that has no confirmed appointment:

```text
availability withdraw --professional PROFESSIONAL_ID --slot SLOT_ID
availability list --professional PROFESSIONAL_ID
```

The slot must belong to the acting professional. Without a confirmed appointment,
withdrawal sets the stored slot to unpublished without deleting it or its
appointment history. Repeating withdrawal is safe. A withdrawn slot cannot
receive new bookings. Publishing that same future start again reuses the retained
slot ID.

Professionals can view their calendar with optional filters:

```text
calendar list --professional PROFESSIONAL_ID
calendar list --professional PROFESSIONAL_ID --date YYYY-MM-DD
calendar list --professional PROFESSIONAL_ID --status CONFIRMED
calendar list --professional PROFESSIONAL_ID --date YYYY-MM-DD --status CANCELLED
```

Replace `YYYY-MM-DD` with an actual date. Without filters, the calendar includes
confirmed and cancelled appointments, both past and future, belonging only to
that professional. The date selects the appointment's start day in the
professional's currently configured time zone. Each row includes the booking
code, client ID/name, slot start and end times, and status. The date and status
filters can be combined. An unmatched query prints `Calendar appointments: 0`.

Professionals can also cancel an appointment belonging to their own calendar:

```text
calendar cancel --professional PROFESSIONAL_ID --appointment APPOINTMENT_ID
calendar list --professional PROFESSIONAL_ID --status CANCELLED
availability list --professional PROFESSIONAL_ID
```

This retains the appointment ID, booking code, client and slot, changes confirmed
status to cancelled, and safely leaves already-cancelled records unchanged.
The released slot can then be withdrawn if still eligible. Cancellation does
not republish a withdrawn slot, affect a replacement booking or remove history.
Another registered professional cannot cancel the appointment.

To permanently remove a cancelled appointment from its professional's calendar:

```text
calendar delete --professional PROFESSIONAL_ID --appointment APPOINTMENT_ID
calendar list --professional PROFESSIONAL_ID --status CANCELLED
appointment list --client CLIENT_ID
```

The appointment must exist, belong to the acting professional's calendar and
already be `CANCELLED`. Deletion removes its ID and booking-code indexes, so it
no longer appears in either lookup or any client/calendar listing. The client,
professional, availability slot and other appointments remain unchanged. A
confirmed appointment must be cancelled first. Deleting an already absent ID
returns an error. This operation removes the record from the current in-memory
repositories; it is different from cancellation, which retains the record.

After booking, the slot disappears from available results. A second booking of
that slot is rejected. Use `help COMMAND` or `COMMAND --help` for usage, and `exit`
or `quit` to close the session.

Names can contain spaces when quoted. The session handles malformed input and
command errors without closing the application.

All data lives in RAM and is discarded when the process ends. Start one
interactive session to perform a workflow involving several commands.
`./run.sh --help` and `./run.sh --version` also work as one-off invocations.

The terminal identifies the acting professional through `--professional` for
publication. This local demonstration does not implement authentication.

## Scripted demonstration

A separate entry point demonstrates publication, booking, availability changes
and double-booking rejection without interactive input:

```bash
./mvnw compile
java -cp target/classes com.appointments.App
```

## Architecture

| Package | Responsibility |
| --- | --- |
| `domain` | Immutable records, required-data validation and state transitions. |
| `repository` | Storage contracts. |
| `repository.memory` | Synchronized Java Collections implementations. |
| `repository.jdbc` | PostgreSQL implementations through `JdbcExecutor` and a `DataSource`. |
| `service` | Registration, availability, booking rules and client/professional calendar queries. |
| `service.dto` | Read-only summaries for client and professional calendar queries. |
| `cli` | Command parsing, terminal input/output and session lifecycle. |

Services receive repository interfaces and a `Clock` through constructors.
Appointment lookup by ID and booking code uses two HashMap indexes with expected
average O(1) lookup. Updates and deletions keep both indexes consistent.
Repository list results are immutable snapshots.

## Current rules

- Slots start on the hour in the professional's zone and last one elapsed hour.
- Publication requires an existing professional acting on their own calendar.
- The same professional cannot publish duplicate slots for one instant.
- Different zone representations of the same instant count as a duplicate.
- Withdrawn slots can be republished while retaining their ID.
- Withdrawal requires the registered professional to own the slot and rejects
  slots referenced by a confirmed appointment. It preserves slots and appointment
  records, safely leaves already-withdrawn slots unpublished and is coordinated
  with booking/rescheduling through shared repository locks.
- Availability includes only future, published slots without a confirmed booking.
- Displayed start/end times use the professional's time zone.
- Booking requires registered client/professional IDs and an existing slot owned
  by that professional. The slot must be published, future and unoccupied.
- Successful bookings are `CONFIRMED` and receive a unique ID and booking code.
- Cancelled records do not occupy slots. Their booking codes remain reserved.
- Rescheduling requires the requesting client to own a confirmed appointment.
  The replacement slot must belong to the same professional and be published,
  future and unoccupied. All checks run before the record is replaced.
- Client cancellation requires the registered client to own the appointment. It
  retains the record and its identity, changes confirmed status to cancelled,
  and safely handles repeated cancellation.
- Professional calendar queries require a registered professional, include only
  appointments linked to that professional's slots, and support optional date
  and status filters. Dates and displayed times use the professional's current
  zone; results are ordered by start instant and returned as immutable snapshots.
- Professional cancellation requires the registered professional to own the
  appointment's slot. It retains identity/history and shares the repository
  lock order with client actions.
- Permanent appointment deletion requires the registered professional to own the
  appointment's slot. Only cancelled records can be deleted. Both lookup indexes
  are updated, preserving all clients, professionals and slots.
- Rejected operations preserve existing data.
- Concurrent booking/rescheduling attempts for one slot produce at most one
  successful reservation of that slot.
- The terminal's default professional zone is `America/Mexico_City`.

## Delivery status

This branch implements US01 through US10 with automated tests. Implementation is
complete for the defined stories; mentor review, acceptance confirmation and
merging the dependent pull requests remain separate delivery steps.
Acceptance criteria are maintained in the corresponding GitHub issues.

Spring Boot, REST endpoints and SQLite work are preserved separately in
`feat/availability-api` for later database/Spring modules. They are not required
to run or verify this branch.