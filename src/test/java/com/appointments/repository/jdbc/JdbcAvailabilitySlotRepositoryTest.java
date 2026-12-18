package com.appointments.repository.jdbc;

import com.appointments.domain.AvailabilitySlot;
import com.appointments.domain.Professional;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcAvailabilitySlotRepositoryTest {

    private static final ZoneId MEXICO = ZoneId.of("America/Mexico_City");
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");

    private JdbcAvailabilitySlotRepository repository;
    private Professional ruiz;
    private Professional sato;

    @BeforeEach
    void createRepository() {
        JdbcExecutor executor = H2TestDatabase.newExecutor();
        JdbcProfessionalRepository professionals = new JdbcProfessionalRepository(executor);
        ruiz = professionals.save(new Professional(UUID.randomUUID(), "Dr. Ruiz", MEXICO));
        sato = professionals.save(new Professional(UUID.randomUUID(), "Dr. Sato", TOKYO));
        repository = new JdbcAvailabilitySlotRepository(executor);
    }

    private AvailabilitySlot slot(Professional owner, int day, int hour) {
        ZonedDateTime start = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, owner.timeZone());
        return new AvailabilitySlot(UUID.randomUUID(), owner.id(), start, true);
    }

    @Test
    void saveThenFindByIdRebuildsTheProfessionalZone() {
        AvailabilitySlot slot = slot(sato, 21, 9);

        repository.save(slot);

        Assertions.assertEquals(Optional.of(slot), repository.findById(slot.id()));
    }

    @Test
    void withdrawIsPersistedAsAnUpdate() {
        AvailabilitySlot slot = repository.save(slot(ruiz, 21, 10));

        repository.save(slot.withdraw());

        Assertions.assertFalse(repository.findById(slot.id()).orElseThrow().published());
        Assertions.assertEquals(1, repository.findAll().size());
    }

    @Test
    void findByProfessionalIdFiltersAndOrdersByStart() {
        AvailabilitySlot late = repository.save(slot(ruiz, 22, 11));
        AvailabilitySlot early = repository.save(slot(ruiz, 21, 9));
        repository.save(slot(sato, 21, 9));

        Assertions.assertEquals(List.of(early, late), repository.findByProfessionalId(ruiz.id()));
        Assertions.assertEquals(3, repository.findAll().size());
    }

    @Test
    void constraintViolationsAreTranslated() {
        AvailabilitySlot first = repository.save(slot(ruiz, 21, 9));
        AvailabilitySlot sameStart = new AvailabilitySlot(
                UUID.randomUUID(), ruiz.id(), first.start(), true);
        AvailabilitySlot unknownOwner = new AvailabilitySlot(
                UUID.randomUUID(), UUID.randomUUID(), first.start(), true);

        Assertions.assertThrows(DataAccessException.class, () -> repository.save(sameStart));
        Assertions.assertThrows(DataAccessException.class, () -> repository.save(unknownOwner));
    }

    @Test
    void nullArgumentsAreRejected() {
        Assertions.assertThrows(NullPointerException.class, () -> repository.save(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findById(null));
        Assertions.assertThrows(NullPointerException.class,
                () -> repository.findByProfessionalId(null));
    }
}
