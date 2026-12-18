package com.appointments.repository.jdbc;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

class DatabaseSettingsTest {

    private static final String URL = "jdbc:postgresql://127.0.0.1:5432/appointments";

    @Test
    void missingOrBlankUrlMeansNoDatabase() {
        Assertions.assertEquals(Optional.empty(), DatabaseSettings.fromEnvironment(Map.of()));
        Assertions.assertEquals(Optional.empty(), DatabaseSettings.fromEnvironment(
                Map.of(DatabaseSettings.URL_VARIABLE, " ")));
    }

    @Test
    void readsAllThreeVariables() {
        DatabaseSettings settings = DatabaseSettings.fromEnvironment(Map.of(
                DatabaseSettings.URL_VARIABLE, URL,
                DatabaseSettings.USER_VARIABLE, "app",
                DatabaseSettings.PASSWORD_VARIABLE, "s3cret")).orElseThrow();

        Assertions.assertEquals(new DatabaseSettings(URL, "app", "s3cret"), settings);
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
                () -> new DatabaseSettings("jdbc:h2:mem:test", "app", "s3cret"));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new DatabaseSettings(URL, " ", "s3cret"));
        Assertions.assertThrows(NullPointerException.class,
                () -> DatabaseSettings.fromEnvironment(null));
    }

    @Test
    void toStringNeverShowsThePassword() {
        String text = new DatabaseSettings(URL, "app", "s3cret").toString();

        Assertions.assertFalse(text.contains("s3cret"));
        Assertions.assertTrue(text.contains("password=***"));
    }

    @Test
    void toDataSourceConfiguresPostgresWithoutConnecting() {
        PGSimpleDataSource dataSource = (PGSimpleDataSource)
                new DatabaseSettings(URL, "app", "s3cret").toDataSource();

        Assertions.assertEquals("appointments", dataSource.getDatabaseName());
        Assertions.assertEquals("app", dataSource.getUser());
    }
}
