package com.appointments.repository.memory;

import com.appointments.domain.AvailabilitySlot;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class InMemoryAvailabilitySlotRepositoryTest {

    private final InMemoryAvailabilitySlotRepository repository =
            new InMemoryAvailabilitySlotRepository();
    private final ZonedDateTime start = ZonedDateTime.parse("2026-12-02T10:00:00Z");

    @Test
    void findsOnlySlotsBelongingToTheSelectedProfessional() {
        UUID owner = UUID.randomUUID();
        AvailabilitySlot first = new AvailabilitySlot(UUID.randomUUID(), owner, start, true);
        AvailabilitySlot second = new AvailabilitySlot(
                UUID.randomUUID(), owner, start.plusHours(1), false);
        AvailabilitySlot other = new AvailabilitySlot(
                UUID.randomUUID(), UUID.randomUUID(), start, true);
        Assertions.assertEquals(first, repository.save(first));
        repository.save(second);
        repository.save(other);

        Assertions.assertEquals(first, repository.findById(first.id()).orElseThrow());
        Assertions.assertEquals(Set.of(first, second),
                Set.copyOf(repository.findByProfessionalId(owner)));
        Assertions.assertEquals(Set.of(first, second, other), Set.copyOf(repository.findAll()));
        Assertions.assertTrue(repository.findByProfessionalId(UUID.randomUUID()).isEmpty());
        Assertions.assertTrue(repository.findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void replacingAnIdRemovesItsOldProfessionalAssociation() {
        AvailabilitySlot original = new AvailabilitySlot(
                UUID.randomUUID(), UUID.randomUUID(), start, true);
        repository.save(original);
        AvailabilitySlot changed = new AvailabilitySlot(
                original.id(), UUID.randomUUID(), start.plusHours(1), false);

        repository.save(changed);

        Assertions.assertEquals(List.of(changed), repository.findAll());
        Assertions.assertEquals(changed, repository.findById(changed.id()).orElseThrow());
        Assertions.assertTrue(repository.findByProfessionalId(original.professionalId()).isEmpty());
        Assertions.assertEquals(List.of(changed),
                repository.findByProfessionalId(changed.professionalId()));
    }

    @Test
    void returnedListsAreImmutableSnapshots() {
        AvailabilitySlot slot = new AvailabilitySlot(
                UUID.randomUUID(), UUID.randomUUID(), start, true);
        repository.save(slot);
        List<AvailabilitySlot> all = repository.findAll();
        List<AvailabilitySlot> byOwner = repository.findByProfessionalId(slot.professionalId());

        Assertions.assertThrows(UnsupportedOperationException.class, all::clear);
        Assertions.assertThrows(UnsupportedOperationException.class, byOwner::clear);
        repository.save(slot.withdraw());

        Assertions.assertEquals(List.of(slot), all);
        Assertions.assertEquals(List.of(slot), byOwner);
        Assertions.assertEquals(List.of(slot.withdraw()), repository.findAll());
    }

    @Test
    void emptyRepositoryReturnsEmptyCollections() {
        Assertions.assertTrue(repository.findAll().isEmpty());
        Assertions.assertTrue(repository.findByProfessionalId(UUID.randomUUID()).isEmpty());
    }

    @Test
    void rejectsMissingRecordsAndLookupIds() {
        Assertions.assertThrows(NullPointerException.class, () -> repository.save(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findById(null));
        Assertions.assertThrows(NullPointerException.class,
                () -> repository.findByProfessionalId(null));
    }
}
