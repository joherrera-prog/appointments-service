package com.appointments.service;

import com.appointments.domain.Client;
import com.appointments.repository.memory.InMemoryClientRepository;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ClientServiceTest {

    @Test
    void registrationGeneratesIndependentIdsAndStoresSuppliedDetails() {
        InMemoryClientRepository repository = new InMemoryClientRepository();
        ClientService service = new ClientService(repository);

        Client first = service.register("Joe Herrera", "joe@example.com");
        Client second = service.register("Joe Herrera", "joe@example.com");

        Assertions.assertNotNull(first.id());
        Assertions.assertNotEquals(first.id(), second.id());
        Assertions.assertEquals("Joe Herrera", first.name());
        Assertions.assertEquals("joe@example.com", first.email());
        Assertions.assertEquals(first, repository.findById(first.id()).orElseThrow());
        Assertions.assertEquals(second, service.findById(second.id()).orElseThrow());
        Assertions.assertTrue(service.findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void rejectsBlankEmailWithoutChangingRegisteredClients() {
        InMemoryClientRepository repository = new InMemoryClientRepository();
        ClientService service = new ClientService(repository);
        Client existing = service.register("Joe", "joe@example.com");

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> service.register("Ana", " "));

        Assertions.assertEquals(existing, service.findById(existing.id()).orElseThrow());
    }

    @Test
    void invalidRegistrationLeavesExistingRecordsUnchanged() {
        InMemoryClientRepository repository = new InMemoryClientRepository();
        ClientService service = new ClientService(repository);
        Client existing = service.register("Existing", "joe@example.com");

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> service.register(" ", "joe@example.com"));
        Assertions.assertThrows(NullPointerException.class,
                () -> service.register("Valid name", null));

        Assertions.assertEquals(existing, service.findById(existing.id()).orElseThrow());
    }
}
