package com.appointments.repository.jdbc;

import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DatabaseSettingsTest {

    // Generated per run so no credential-like literal is committed.
    private static final String PASSWORD = UUID.randomUUID().toString();

    private static final String URL = "jdbc:postgresql://127.0.0.1:5432/appointments";

    private static Map<String, String> environment(String poolSize) {
        return poolSize == null
                ? Map.of(DatabaseSettings.URL_VARIABLE, URL,
                        DatabaseSettings.USER_VARIABLE, "app",
                        DatabaseSettings.PASSWORD_VARIABLE, PASSWORD)
                : Map.of(DatabaseSettings.URL_VARIABLE, URL,
                        DatabaseSettings.USER_VARIABLE, "app",
                        DatabaseSettings.PASSWORD_VARIABLE, PASSWORD,
                        DatabaseSettings.POOL_SIZE_VARIABLE, poolSize);
    }

    @Test
    void missingOrBlankUrlMeansNoDatabase() {
        Assertions.assertEquals(Optional.empty(), DatabaseSettings.fromEnvironment(Map.of()));
        Assertions.assertEquals(Optional.empty(), DatabaseSettings.fromEnvironment(
                Map.of(DatabaseSettings.URL_VARIABLE, " ")));
    }

    @Test
    void readsVariablesAndUsesTheDefaultPoolSize() {
        DatabaseSettings settings = DatabaseSettings.fromEnvironment(environment(null)).orElseThrow();

        Assertions.assertEquals(new DatabaseSettings(
                URL, "app", PASSWORD, DatabaseSettings.DEFAULT_POOL_SIZE), settings);
    }

    @Test
    void readsAnExplicitPoolSize() {
        DatabaseSettings settings = DatabaseSettings.fromEnvironment(environment(" 12 ")).orElseThrow();

        Assertions.assertEquals(12, settings.poolSize());
    }

    @Test
    void urlWithoutCredentialsIsRejected() {
        Map<String, String> environment = Map.of(DatabaseSettings.URL_VARIABLE, URL);

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> DatabaseSettings.fromEnvironment(environment));
    }

    @Test
    void invalidValuesAreRejected() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new DatabaseSettings("jdbc:h2:mem:test", "app", PASSWORD, 5));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new DatabaseSettings(URL, " ", PASSWORD, 5));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new DatabaseSettings(URL, "app", PASSWORD, 0));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new DatabaseSettings(URL, "app", PASSWORD, 51));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> DatabaseSettings.fromEnvironment(environment("many")));
        Assertions.assertThrows(NullPointerException.class,
                () -> DatabaseSettings.fromEnvironment(null));
    }

    @Test
    void toStringNeverShowsThePassword() {
        String text = new DatabaseSettings(URL, "app", PASSWORD, 5).toString();

        Assertions.assertFalse(text.contains(PASSWORD));
        Assertions.assertTrue(text.contains("password=***"));
    }

    @Test
    void toDataSourceConfiguresALazyPoolWithoutConnecting() {
        try (HikariDataSource pool = new DatabaseSettings(URL, "app", PASSWORD, 7).toDataSource()) {
            Assertions.assertEquals(URL, pool.getJdbcUrl());
            Assertions.assertEquals("app", pool.getUsername());
            Assertions.assertEquals(7, pool.getMaximumPoolSize());
            Assertions.assertNull(pool.getHikariPoolMXBean(), "The pool must not start before first use");
        }
    }
}
