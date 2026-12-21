package com.appointments.repository.jdbc;

import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

// Connection settings read from environment variables; the password never appears in toString.
public record DatabaseSettings(String url, String user, String password, int poolSize) {

    public static final String URL_VARIABLE = "APPOINTMENTS_DB_URL";
    public static final String USER_VARIABLE = "APPOINTMENTS_DB_USER";
    public static final String PASSWORD_VARIABLE = "APPOINTMENTS_DB_PASSWORD";
    public static final String POOL_SIZE_VARIABLE = "APPOINTMENTS_DB_POOL_SIZE";

    // The CLI runs one command at a time, so a few connections are enough.
    public static final int DEFAULT_POOL_SIZE = 5;
    private static final int MAX_POOL_SIZE = 50;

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
        if (poolSize < 1 || poolSize > MAX_POOL_SIZE) {
            throw new IllegalArgumentException(
                    "Pool size must be between 1 and " + MAX_POOL_SIZE + ".");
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
                require(environment, PASSWORD_VARIABLE),
                poolSize(environment.get(POOL_SIZE_VARIABLE))));
    }

    // Build a HikariCP pool. The no-argument constructor starts it lazily, on the first
    // getConnection(), so creating the settings never opens a connection by itself.
    public HikariDataSource toDataSource() {
        HikariDataSource pool = new HikariDataSource();
        pool.setPoolName("appointments-pool");
        pool.setJdbcUrl(url);
        pool.setUsername(user);
        pool.setPassword(password);
        pool.setMaximumPoolSize(poolSize);
        pool.setMinimumIdle(1);
        return pool;
    }

    @Override
    public String toString() {
        return "DatabaseSettings[url=" + url + ", user=" + user
                + ", password=***, poolSize=" + poolSize + "]";
    }

    private static String require(Map<String, String> environment, String name) {
        String value = environment.get(name);
        if (value == null) {
            throw new IllegalArgumentException(name + " must be set when " + URL_VARIABLE + " is set.");
        }
        return value;
    }

    private static int poolSize(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_POOL_SIZE;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(POOL_SIZE_VARIABLE + " must be a whole number.", e);
        }
    }
}
