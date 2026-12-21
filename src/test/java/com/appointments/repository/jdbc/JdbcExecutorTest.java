package com.appointments.repository.jdbc;

import com.appointments.domain.Client;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcExecutorTest {

    private static final RowMapper<Client> CLIENT_MAPPER = resultSet -> new Client(
            resultSet.getObject("id", UUID.class),
            resultSet.getString("name"),
            resultSet.getString("email"));

    private static final String INSERT_CLIENT =
            "INSERT INTO clients (id, name, email) VALUES (?, ?, ?)";

    private JdbcExecutor executor;

    @BeforeEach
    void createFreshDatabase() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1;INIT=RUNSCRIPT FROM 'classpath:db/jdbc-executor-test.sql'");
        executor = new JdbcExecutor(dataSource);
    }

    @Test
    void executeWithVarargsInsertsRowAndReturnsAffectedCount() {
        Client maria = new Client(UUID.randomUUID(), "Maria Garcia", "maria@example.com");

        int inserted = executor.execute(INSERT_CLIENT, maria.id(), maria.name(), maria.email());

        Assertions.assertEquals(1, inserted);
        Assertions.assertEquals(Optional.of(maria),
                executor.findOne("SELECT * FROM clients WHERE id = ?", CLIENT_MAPPER, maria.id()));
    }

    @Test
    void executeWithConsumerLetsCallerBindParameters() {
        Client luis = new Client(UUID.randomUUID(), "Luis Torres", "luis@example.com");

        int inserted = executor.execute(INSERT_CLIENT, statement -> {
            try {
                statement.setObject(1, luis.id());
                statement.setString(2, luis.name());
                statement.setString(3, luis.email());
            } catch (SQLException e) {
                throw new DataAccessException("Failed to bind client", e);
            }
        });

        Assertions.assertEquals(1, inserted);
        Assertions.assertEquals(List.of(luis),
                executor.findMany("SELECT * FROM clients", CLIENT_MAPPER));
    }

    @Test
    void executeReturnsZeroWhenNoRowMatches() {
        int updated = executor.execute("UPDATE clients SET name = ? WHERE id = ?",
                "Nobody", UUID.randomUUID());

        Assertions.assertEquals(0, updated);
    }

    @Test
    void executeWrapsConstraintViolationsInDataAccessException() {
        UUID id = UUID.randomUUID();
        executor.execute(INSERT_CLIENT, id, "Sofia Rossi", "sofia@example.com");

        DataAccessException duplicate = Assertions.assertThrows(DataAccessException.class,
                () -> executor.execute(INSERT_CLIENT, id, "Other", "other@example.com"));
        Assertions.assertInstanceOf(SQLException.class, duplicate.getCause());
        Assertions.assertThrows(DataAccessException.class,
                () -> executor.execute(INSERT_CLIENT, UUID.randomUUID(), null, "x@example.com"));
    }

    @Test
    void findOneReturnsEmptyWhenNoRowMatches() {
        Assertions.assertTrue(executor.findOne("SELECT * FROM clients WHERE id = ?",
                CLIENT_MAPPER, UUID.randomUUID()).isEmpty());
    }

    @Test
    void findOneRejectsMoreThanOneRow() {
        executor.execute(INSERT_CLIENT, UUID.randomUUID(), "Ana", "same@example.com");
        executor.execute(INSERT_CLIENT, UUID.randomUUID(), "Ben", "same@example.com");

        Assertions.assertThrows(DataAccessException.class,
                () -> executor.findOne("SELECT * FROM clients WHERE email = ?",
                        CLIENT_MAPPER, "same@example.com"));
    }

    @Test
    void findManyReturnsRowsInQueryOrderOrEmptyList() {
        Assertions.assertEquals(List.of(),
                executor.findMany("SELECT * FROM clients", CLIENT_MAPPER));
        Client ana = new Client(UUID.randomUUID(), "Ana", "ana@example.com");
        Client ben = new Client(UUID.randomUUID(), "Ben", "ben@example.com");
        executor.execute(INSERT_CLIENT, ben.id(), ben.name(), ben.email());
        executor.execute(INSERT_CLIENT, ana.id(), ana.name(), ana.email());

        Assertions.assertEquals(List.of(ana, ben),
                executor.findMany("SELECT * FROM clients ORDER BY name", CLIENT_MAPPER));
    }

    @Test
    void parameterValuesAreNeverExecutedAsSql() {
        executor.execute(INSERT_CLIENT, UUID.randomUUID(), "Maria Garcia", "maria@example.com");

        List<Client> found = executor.findMany("SELECT * FROM clients WHERE name = ?",
                CLIENT_MAPPER, "' OR '1'='1");

        Assertions.assertEquals(List.of(), found);
    }

    @Test
    void wrapsInvalidSqlInDataAccessException() {
        Assertions.assertThrows(DataAccessException.class,
                () -> executor.findMany("SELECT * FROM missing_table", CLIENT_MAPPER));
    }

    @Test
    void transactionCommitsEveryStatementWhenWorkReturns() {
        Client ana = new Client(UUID.randomUUID(), "Ana Ruiz", "ana@example.com");
        Client leo = new Client(UUID.randomUUID(), "Leo Diaz", "leo@example.com");

        int inserted = executor.inTransaction(transaction ->
                transaction.execute(INSERT_CLIENT, ana.id(), ana.name(), ana.email())
                        + transaction.execute(INSERT_CLIENT, leo.id(), leo.name(), leo.email()));

        Assertions.assertEquals(2, inserted);
        Assertions.assertEquals(2, executor.findMany("SELECT * FROM clients", CLIENT_MAPPER).size());
    }

    @Test
    void transactionRollsBackEarlierStatementsWhenWorkThrows() {
        Client ana = new Client(UUID.randomUUID(), "Ana Ruiz", "ana@example.com");

        IllegalStateException failure = Assertions.assertThrows(IllegalStateException.class,
                () -> executor.inTransaction(transaction -> {
                    transaction.execute(INSERT_CLIENT, ana.id(), ana.name(), ana.email());
                    throw new IllegalStateException("Simulated failure");
                }));

        Assertions.assertEquals("Simulated failure", failure.getMessage());
        Assertions.assertEquals(List.of(), executor.findMany("SELECT * FROM clients", CLIENT_MAPPER));
    }

    @Test
    void transactionSeesItsOwnUncommittedWrites() {
        Client ana = new Client(UUID.randomUUID(), "Ana Ruiz", "ana@example.com");

        Optional<Client> seen = executor.inTransaction(Connection.TRANSACTION_SERIALIZABLE,
                transaction -> {
                    transaction.execute(INSERT_CLIENT, ana.id(), ana.name(), ana.email());
                    return transaction.findOne(
                            "SELECT * FROM clients WHERE id = ?", CLIENT_MAPPER, ana.id());
                });

        Assertions.assertEquals(Optional.of(ana), seen);
    }

    @Test
    void transactionRejectsUnknownIsolationLevelAndNesting() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> executor.inTransaction(Connection.TRANSACTION_NONE, transaction -> 0));
        Assertions.assertThrows(IllegalStateException.class,
                () -> executor.inTransaction(transaction ->
                        transaction.inTransaction(nested -> 0)));
        Assertions.assertThrows(NullPointerException.class,
                () -> executor.inTransaction(null));
    }

    @Test
    void dataAccessExceptionExposesSqlState() {
        DataAccessException failure = Assertions.assertThrows(DataAccessException.class,
                () -> executor.findMany("SELECT * FROM missing_table", CLIENT_MAPPER));

        Assertions.assertEquals(Optional.of("42S02"), failure.sqlState());
        Assertions.assertEquals(Optional.empty(), new DataAccessException("No cause").sqlState());
    }

    @Test
    void rejectsMissingCollaborators() {
        Assertions.assertThrows(NullPointerException.class, () -> new JdbcExecutor(null));
        Assertions.assertThrows(NullPointerException.class,
                () -> executor.findOne("SELECT 1", null));
        Assertions.assertThrows(NullPointerException.class,
                () -> executor.execute(null, "value"));
    }
}
