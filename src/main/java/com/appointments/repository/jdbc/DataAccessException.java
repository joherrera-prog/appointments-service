package com.appointments.repository.jdbc;

import java.sql.SQLException;
import java.util.Optional;

// Unchecked wrapper so callers above the repository layer never handle SQLException.
public class DataAccessException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DataAccessException(String message) {
        super(message);
    }

    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }

    // The first SQLState in the cause chain, e.g. "40001" for a serialization failure.
    public Optional<String> sqlState() {
        for (Throwable cause = getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlException && sqlException.getSQLState() != null) {
                return Optional.of(sqlException.getSQLState());
            }
        }
        return Optional.empty();
    }
}
