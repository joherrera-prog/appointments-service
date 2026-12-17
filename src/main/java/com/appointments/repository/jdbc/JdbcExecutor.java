package com.appointments.repository.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import javax.sql.DataSource;

// Run parameterized SQL with try-with-resources and translate SQLException.
public final class JdbcExecutor {

    private final DataSource dataSource;

    public JdbcExecutor(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "DataSource must not be null.");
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
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Failed to execute: " + sql, e);
        }
    }

    private <R> R query(String sql, Object[] params, ResultSetExtractor<R> extractor) {
        Objects.requireNonNull(sql, "SQL must not be null.");
        Objects.requireNonNull(params, "Parameters must not be null.");
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bindAll(statement, params);
            try (ResultSet resultSet = statement.executeQuery()) {
                return extractor.extract(resultSet);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Failed to query: " + sql, e);
        }
    }

    private static void bindAll(PreparedStatement statement, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            statement.setObject(i + 1, params[i]);
        }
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
