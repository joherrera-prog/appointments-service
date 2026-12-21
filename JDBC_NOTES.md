# JDBC Notes — Module 4: Data Access with JDBC

What I learned while building the JDBC layer in `repository/jdbc` (issue #32).

## Layers

```text
JdbcClientRepository, JdbcProfessionalRepository, ...   SQL + RowMapper per aggregate
        │
JdbcExecutor                                             connection, statement, binding, errors
        │
javax.sql.DataSource                                     where connections come from
```

The repositories only know SQL strings and how to map a row. `JdbcExecutor` owns the JDBC
ceremony: opening the connection, preparing the statement, binding values, closing everything
with try-with-resources and translating `SQLException` into the unchecked `DataAccessException`.

## The two `execute` variants

| | `execute(String sql, Object... params)` | `execute(String sql, Consumer<PreparedStatement> binder)` |
|---|---|---|
| Binding | `setObject(i + 1, params[i])` for every value, in order | The caller calls `setString`, `setObject`, `setNull`… itself |
| Typical call | `executor.execute(UPSERT, client.id(), client.name(), client.email())` | `executor.execute(INSERT, statement -> { ... })` |
| Readability | One line per statement | A lambda with a `try/catch` inside |
| Type control | The driver infers the SQL type from the Java object | Explicit setter per column (e.g. `setNull(3, Types.VARCHAR)`) |
| `SQLException` | Handled by the executor | `Consumer.accept` cannot throw checked exceptions, so the lambda must catch and wrap it |
| Used by | All four repositories | Only `JdbcExecutorTest` today |

**When to use which.** The varargs version covers almost every case and keeps repositories short.
The `Consumer` version is the escape hatch for when `setObject` is not enough: typed nulls,
streams or BLOBs, arrays, or driver-specific setters.

**Trade-off of `Consumer`.** It is a standard functional interface, so callers need nothing new,
but its `accept` method does not declare `SQLException`. Internally the executor uses a private
`StatementBinder` interface that *does* declare it; a public version of that interface would remove
the `try/catch` from callers at the cost of one more type in the API.

**Placeholders bind values only.** `?` can replace a value, never a table, column or `ORDER BY`
direction. Identifiers stay constant in the SQL string; that is what makes the code safe from
SQL injection (see the `jdbc-practice` demo).

## `DataSource` vs `DriverManager`

| | `DriverManager.getConnection(url, user, password)` | `DataSource.getConnection()` |
|---|---|---|
| Where the configuration lives | In the code that asks for the connection | In the object that is built once and injected |
| Connection pooling | None: every call opens a new physical connection | Possible: a pooled implementation (e.g. HikariCP) returns borrowed connections |
| `close()` | Closes the socket | With a pool, returns the connection to the pool |
| Testing | Needs a real URL in the class under test | Inject an H2 `JdbcDataSource` in tests and a PostgreSQL one in production |
| Coupling | Static call, hard to replace | Interface injected by constructor, like the `Clock` |

**Decision.** `JdbcExecutor` receives a `DataSource` through its constructor. Tests pass an
in-memory H2 data source with a fresh database per test; the application passes a HikariCP pool
built by `DatabaseSettings.toDataSource()`. Switching from `PGSimpleDataSource` to the pool changed
only that method: no repository or executor code changed. The measurements behind the pool are in
`jdbc-practice#2` (20 threads × 1 s query: 20.18 s with one shared connection, 2.02 s with a pool of 10).

**Pool settings in the capstone.**
- Maximum size 5 by default (`APPOINTMENTS_DB_POOL_SIZE`, 1–50): the CLI runs one command at a time,
  and every extra connection is a PostgreSQL backend process.
- `minimumIdle = 1`: a short command does not open connections it will never use.
- Lazy start (`new HikariDataSource()` plus setters): building the settings never connects; the pool
  starts on the first `getConnection()`.
- `Repositories` is `AutoCloseable`; `SchedulerCommand.main` closes it, which shuts the pool down.
- HikariCP logs through SLF4J; `slf4j-jdk14` routes it to `java.util.logging`, and the CLI shows only
  its warnings.

## Upserts with standard `MERGE`

`save` keeps the in-memory semantics: insert when the id is new, replace when it exists.
PostgreSQL's idiomatic `INSERT … ON CONFLICT DO UPDATE` does not run in H2, so the repositories use
SQL-standard `MERGE … USING (VALUES …) AS source (...)`, with `CAST(? AS …)` so both databases know
the parameter types. Under heavy concurrency `MERGE` can raise a unique violation where
`ON CONFLICT` would not; that is acceptable for this project and surfaces as `DataAccessException`.

## Time zones

`TIMESTAMPTZ` stores an instant, not a zone. pgjdbc binds `OffsetDateTime` (not `ZonedDateTime`
or `Instant`), so the slot repository saves `start().toOffsetDateTime()` and, when reading,
joins `professionals.time_zone` to rebuild the `ZonedDateTime` with `atZoneSameInstant`.

## Testing strategy

- **H2 in memory** (`H2TestDatabase`, `db/h2-schema.sql`): fast, runs in `./mvnw verify`, covers
  mapping, upserts, ordering, foreign keys, unique constraints and null checks.
- **PostgreSQL** (manual, inside `BEGIN … ROLLBACK`): covers what H2 cannot express, such as
  the partial index `one_confirmed_appointment_per_slot` and the regex `CHECK` constraints.
  Verified on 2026-12-18. Testcontainers would automate this in a larger project.

## Known difference with the in-memory repositories

A duplicate booking code throws `IllegalArgumentException` in memory but `DataAccessException`
with JDBC. Services that catch the former will need to handle the latter once the CLI uses JDBC.
