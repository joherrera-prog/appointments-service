package com.appointments.repository.memory;

import com.appointments.domain.Client;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class InMemoryClientRepositoryTest {

    @Test
    void savesIndependentRecordsAndUpdatesOnlyTheMatchingId() {
        InMemoryClientRepository repository = new InMemoryClientRepository();
        Client first = new Client(UUID.randomUUID(), "First", "joe@example.com");
        Client second = new Client(UUID.randomUUID(), "Second", "joe@example.com");
        Assertions.assertEquals(first, repository.save(first));
        repository.save(second);
        Client updated = new Client(first.id(), "Updated", "new@example.com");

        repository.save(updated);

        Assertions.assertEquals(updated, repository.findById(first.id()).orElseThrow());
        Assertions.assertEquals(second, repository.findById(second.id()).orElseThrow());
    }

    @Test
    void unknownIdsReturnEmpty() {
        Assertions.assertTrue(new InMemoryClientRepository()
                .findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void rejectsMissingRecordsAndLookupIds() {
        InMemoryClientRepository repository = new InMemoryClientRepository();
        Assertions.assertThrows(NullPointerException.class, () -> repository.save(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findById(null));
    }
}
