package com.appointments.repository.jdbc;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.postgresql.ds.PGSimpleDataSource;

// Connection settings read from environment variables; the password never appears in toString.
public record DatabaseSettings(String url, String user, String password) {

    public static final String URL_VARIABLE = "APPOINTMENTS_DB_URL";
    public static final String USER_VARIABLE = "APPOINTMENTS_DB_USER";
    public static final String PASSWORD_VARIABLE = "APPOINTMENTS_DB_PASSWORD";

    public DatabaseSettings {
        Objects.requireNonNull(url, "Database URL must not be null.");
        Objects.requireNonNull(user, "Database user must not be null.");
        Objects.requireNonNull(password, "Database password must not be null.");
        if (!url.startsWith("jdbc:postgresql:")) {
            throw new IllegalArgumentException(
                    "Database URL must start with jdbc:postgresql:");
        }
        if (user.isBlank()) {
            throw new IllegalArgumentException("Database user must not be blank.");
        }
    }

    // Return empty when the URL variable is missing or blank, so the caller can use memory.
    public static Optional<DatabaseSettings> fromEnvironment(Map<String, String> environment) {
        Objects.requireNonNull(environment, "Environment must not be null.");
        String url = environment.get(URL_VARIABLE);
        if (url == null || url.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new DatabaseSettings(
                url,
                require(environment, USER_VARIABLE),
                require(environment, PASSWORD_VARIABLE)));
    }

    public DataSource toDataSource() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setURL(url);
        dataSource.setUser(user);
        dataSource.setPassword(password);
        return dataSource;
    }

    @Override
    public String toString() {
        return "DatabaseSettings[url=" + url + ", user=" + user + ", password=***]";
    }

    private static String require(Map<String, String> environment, String name) {
        String value = environment.get(name);
        if (value == null) {
            throw new IllegalArgumentException(name + " must be set when " + URL_VARIABLE + " is set.");
        }
        return value;
    }
}
