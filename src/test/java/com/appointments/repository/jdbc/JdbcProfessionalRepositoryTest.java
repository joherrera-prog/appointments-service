package com.appointments.repository.jdbc;

import com.appointments.domain.Professional;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcProfessionalRepositoryTest {

    private JdbcProfessionalRepository repository;

    @BeforeEach
    void createRepository() {
        repository = new JdbcProfessionalRepository(H2TestDatabase.newExecutor());
    }

    @Test
    void saveThenFindByIdKeepsTheTimeZone() {
        Professional professional = new Professional(
                UUID.randomUUID(), "Dr. Ruiz", ZoneId.of("America/Mexico_City"));

        repository.save(professional);

        Assertions.assertEquals(Optional.of(professional), repository.findById(professional.id()));
    }

    @Test
    void saveWithExistingIdReplacesTheProfessional() {
        UUID id = UUID.randomUUID();
        repository.save(new Professional(id, "Dr. Ruiz", ZoneId.of("America/Mexico_City")));
        Professional updated = new Professional(id, "Dr. Ruiz", ZoneId.of("Europe/Madrid"));

        repository.save(updated);

        Assertions.assertEquals(Optional.of(updated), repository.findById(id));
    }

    @Test
    void findByIdReturnsEmptyForUnknownId() {
        Assertions.assertTrue(repository.findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void nullArgumentsAreRejected() {
        Assertions.assertThrows(NullPointerException.class, () -> repository.save(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findById(null));
    }
}
