package com.appointments.repository.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.sql.DataSource;

// Run parameterized SQL with try-with-resources and translate SQLException.
// Outside a transaction every call borrows its own connection and auto-commits.
public final class JdbcExecutor {

    private static final Set<Integer> ISOLATION_LEVELS = Set.of(
            Connection.TRANSACTION_READ_UNCOMMITTED,
            Connection.TRANSACTION_READ_COMMITTED,
            Connection.TRANSACTION_REPEATABLE_READ,
            Connection.TRANSACTION_SERIALIZABLE);

    private final DataSource dataSource;

    // Set only for the executor handed to a transaction callback.
    private final Connection transactionConnection;

    public JdbcExecutor(DataSource dataSource) {
        this(dataSource, null);
    }

    private JdbcExecutor(DataSource dataSource, Connection transactionConnection) {
        this.dataSource = Objects.requireNonNull(dataSource, "DataSource must not be null.");
        this.transactionConnection = transactionConnection;
    }

    // Run the work on one connection with the database's default isolation level.
    public <T> T inTransaction(Function<JdbcExecutor, T> work) {
        return inTransaction(null, work);
    }

    // Run the work on one connection: commit if it returns, roll back if it throws.
    // The level is one of the Connection.TRANSACTION_* constants.
    public <T> T inTransaction(int isolationLevel, Function<JdbcExecutor, T> work) {
        if (!ISOLATION_LEVELS.contains(isolationLevel)) {
            throw new IllegalArgumentException("Unknown isolation level: " + isolationLevel);
        }
        return inTransaction(Integer.valueOf(isolationLevel), work);
    }

    private <T> T inTransaction(Integer isolationLevel, Function<JdbcExecutor, T> work) {
        Objects.requireNonNull(work, "Transaction work must not be null.");
        if (transactionConnection != null) {
            throw new IllegalStateException("Nested transactions are not supported.");
        }
        try (Connection connection = dataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            int previousLevel = connection.getTransactionIsolation();
            if (isolationLevel != null) {
                connection.setTransactionIsolation(isolationLevel);
            }
            connection.setAutoCommit(false);
            try {
                T result = work.apply(new JdbcExecutor(dataSource, connection));
                connection.commit();
                return result;
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                throw e;
            } finally {
                // Return the connection to the pool as it was borrowed.
                connection.setAutoCommit(autoCommit);
                connection.setTransactionIsolation(previousLevel);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Transaction failed", e);
        }
    }

    private static void rollback(Connection connection, Exception failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    // Bind each value in order to the ? placeholders and return the affected row count.
    public int execute(String sql, Object... params) {
        Objects.requireNonNull(params, "Parameters must not be null.");
        return executeUpdate(sql, statement -> bindAll(statement, params));
    }

    // Let the caller bind the placeholders; the binder must handle SQLException itself.
    public int execute(String sql, Consumer<PreparedStatement> binder) {
        Objects.requireNonNull(binder, "Binder must not be null.");
        return executeUpdate(sql, binder::accept);
    }

    // Return the single matching row, empty when none, and fail when there are more.
    public <T> Optional<T> findOne(String sql, RowMapper<T> mapper, Object... params) {
        Objects.requireNonNull(mapper, "Row mapper must not be null.");
        return query(sql, params, resultSet -> {
            if (!resultSet.next()) {
                return Optional.empty();
            }
            T row = mapper.map(resultSet);
            if (resultSet.next()) {
                throw new DataAccessException("Expected at most one row but found more: " + sql);
            }
            return Optional.of(row);
        });
    }

    // Return every matching row in the order the query produces them.
    public <T> List<T> findMany(String sql, RowMapper<T> mapper, Object... params) {
        Objects.requireNonNull(mapper, "Row mapper must not be null.");
        return query(sql, params, resultSet -> {
            List<T> rows = new ArrayList<>();
            while (resultSet.next()) {
                rows.add(mapper.map(resultSet));
            }
            return rows;
        });
    }

    private int executeUpdate(String sql, StatementBinder binder) {
        Objects.requireNonNull(sql, "SQL must not be null.");
        try {
            return withConnection(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    binder.bind(statement);
                    return statement.executeUpdate();
                }
            });
        } catch (SQLException e) {
            throw new DataAccessException("Failed to execute: " + sql, e);
        }
    }

    private <R> R query(String sql, Object[] params, ResultSetExtractor<R> extractor) {
        Objects.requireNonNull(sql, "SQL must not be null.");
        Objects.requireNonNull(params, "Parameters must not be null.");
        try {
            return withConnection(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    bindAll(statement, params);
                    try (ResultSet resultSet = statement.executeQuery()) {
                        return extractor.extract(resultSet);
                    }
                }
            });
        } catch (SQLException e) {
            throw new DataAccessException("Failed to query: " + sql, e);
        }
    }

    // Reuse the transaction's connection, or borrow one and give it back afterwards.
    private <R> R withConnection(ConnectionWork<R> work) throws SQLException {
        if (transactionConnection != null) {
            return work.apply(transactionConnection);
        }
        try (Connection connection = dataSource.getConnection()) {
            return work.apply(connection);
        }
    }

    private static void bindAll(PreparedStatement statement, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            statement.setObject(i + 1, params[i]);
        }
    }

    @FunctionalInterface
    private interface ConnectionWork<R> {
        R apply(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement statement) throws SQLException;
    }

    @FunctionalInterface
    private interface ResultSetExtractor<R> {
        R extract(ResultSet resultSet) throws SQLException;
    }
}
