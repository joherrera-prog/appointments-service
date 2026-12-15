package com.appointments.repository.memory;

import com.appointments.domain.Professional;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class InMemoryProfessionalRepositoryTest {

    @Test
    void savesIndependentRecordsAndUpdatesOnlyTheMatchingId() {
        InMemoryProfessionalRepository repository = new InMemoryProfessionalRepository();
        Professional first = new Professional(UUID.randomUUID(), "First", ZoneId.of("UTC"));
        Professional second = new Professional(UUID.randomUUID(), "Second", ZoneId.of("UTC"));
        Assertions.assertEquals(first, repository.save(first));
        repository.save(second);
        Professional updated = new Professional(first.id(), "Updated", ZoneId.of("America/Mexico_City"));

        repository.save(updated);

        Assertions.assertEquals(updated, repository.findById(first.id()).orElseThrow());
        Assertions.assertEquals(second, repository.findById(second.id()).orElseThrow());
    }

    @Test
    void unknownIdsReturnEmpty() {
        Assertions.assertTrue(new InMemoryProfessionalRepository()
                .findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void rejectsMissingRecordsAndLookupIds() {
        InMemoryProfessionalRepository repository = new InMemoryProfessionalRepository();
        Assertions.assertThrows(NullPointerException.class, () -> repository.save(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findById(null));
    }
}
