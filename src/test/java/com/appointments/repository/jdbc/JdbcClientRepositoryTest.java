package com.appointments.repository.jdbc;

import com.appointments.domain.Client;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcClientRepositoryTest {

    private JdbcClientRepository repository;

    @BeforeEach
    void createRepository() {
        repository = new JdbcClientRepository(H2TestDatabase.newExecutor());
    }

    @Test
    void saveThenFindByIdReturnsTheClient() {
        Client client = new Client(UUID.randomUUID(), "Ana", "ana@example.com");

        repository.save(client);

        Assertions.assertEquals(Optional.of(client), repository.findById(client.id()));
    }

    @Test
    void saveWithExistingIdReplacesTheClient() {
        UUID id = UUID.randomUUID();
        repository.save(new Client(id, "Ana", "ana@example.com"));
        Client updated = new Client(id, "Ana Lopez", "ana.lopez@example.com");

        repository.save(updated);

        Assertions.assertEquals(Optional.of(updated), repository.findById(id));
    }

    @Test
    void findByIdReturnsEmptyAndNullsAreRejected() {
        Assertions.assertTrue(repository.findById(UUID.randomUUID()).isEmpty());
        Assertions.assertThrows(NullPointerException.class, () -> repository.save(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findById(null));
    }
}
