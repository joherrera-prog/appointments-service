package com.appointments.service;

import com.appointments.domain.Professional;
import com.appointments.repository.memory.InMemoryProfessionalRepository;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ProfessionalServiceTest {

    @Test
    void registrationGeneratesIndependentIdsAndStoresSuppliedDetails() {
        InMemoryProfessionalRepository repository = new InMemoryProfessionalRepository();
        ProfessionalService service = new ProfessionalService(repository);

        Professional first = service.register("Joe Herrera", ZoneId.of("America/Mexico_City"));
        Professional second = service.register("Joe Herrera", ZoneId.of("America/Mexico_City"));

        Assertions.assertNotNull(first.id());
        Assertions.assertNotEquals(first.id(), second.id());
        Assertions.assertEquals("Joe Herrera", first.name());
        Assertions.assertEquals(ZoneId.of("America/Mexico_City"), first.timeZone());
        Assertions.assertEquals(first, repository.findById(first.id()).orElseThrow());
        Assertions.assertEquals(second, service.findById(second.id()).orElseThrow());
        Assertions.assertTrue(service.findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void invalidRegistrationLeavesExistingRecordsUnchanged() {
        InMemoryProfessionalRepository repository = new InMemoryProfessionalRepository();
        ProfessionalService service = new ProfessionalService(repository);
        Professional existing = service.register("Existing", ZoneId.of("America/Mexico_City"));

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> service.register(" ", ZoneId.of("America/Mexico_City")));
        Assertions.assertThrows(NullPointerException.class,
                () -> service.register("Valid name", null));

        Assertions.assertEquals(existing, service.findById(existing.id()).orElseThrow());
    }
}
