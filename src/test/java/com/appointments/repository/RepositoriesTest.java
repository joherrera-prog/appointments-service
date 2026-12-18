package com.appointments.repository;

import com.appointments.repository.jdbc.DatabaseSettings;
import com.appointments.repository.jdbc.JdbcClientRepository;
import com.appointments.repository.memory.InMemoryClientRepository;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class RepositoriesTest {

    // Generated per run so no credential-like literal is committed.
    private static final String PASSWORD = UUID.randomUUID().toString();

    @Test
    void withoutDatabaseUrlTheApplicationUsesMemory() {
        Repositories repositories = Repositories.fromEnvironment(Map.of());

        Assertions.assertEquals("in-memory", repositories.storage());
        Assertions.assertInstanceOf(InMemoryClientRepository.class, repositories.clients());
    }

    @Test
    void withDatabaseUrlTheApplicationUsesJdbc() {
        Repositories repositories = Repositories.fromEnvironment(Map.of(
                DatabaseSettings.URL_VARIABLE, "jdbc:postgresql://127.0.0.1:5432/appointments",
                DatabaseSettings.USER_VARIABLE, "app",
                DatabaseSettings.PASSWORD_VARIABLE, PASSWORD));

        Assertions.assertEquals("PostgreSQL", repositories.storage());
        Assertions.assertInstanceOf(JdbcClientRepository.class, repositories.clients());
    }

    @Test
    void everyRepositoryIsRequired() {
        Repositories memory = Repositories.inMemory();

        Assertions.assertThrows(NullPointerException.class, () -> new Repositories(
                "broken", null, memory.professionals(), memory.slots(), memory.appointments()));
    }
}
