package com.appointments.repository.memory;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class InMemoryAppointmentRepositoryTest {

    private final InMemoryAppointmentRepository repository = new InMemoryAppointmentRepository();

    @Test
    void savesMultipleRecordsAndFindsEachByBothKeys() {
        Appointment first = appointment(UUID.randomUUID(), "APT-1");
        Appointment second = appointment(UUID.randomUUID(), "APT-2");
        Assertions.assertEquals(first, repository.save(first));
        repository.save(second);

        for (Appointment stored : List.of(first, second)) {
            Assertions.assertEquals(stored, repository.findById(stored.id()).orElseThrow());
            Assertions.assertEquals(stored,
                    repository.findByBookingCode(stored.bookingCode()).orElseThrow());
        }
        Assertions.assertEquals(Set.of(first, second), Set.copyOf(repository.findAll()));
    }

    @Test
    void updatingWithoutChangingCodeKeepsTheCodeIndex() {
        Appointment original = appointment(UUID.randomUUID(), "APT-1");
        repository.save(original);
        Appointment cancelled = original.cancel();

        repository.save(cancelled);

        Assertions.assertEquals(List.of(cancelled), repository.findAll());
        Assertions.assertEquals(cancelled, repository.findById(original.id()).orElseThrow());
        Assertions.assertEquals(cancelled,
                repository.findByBookingCode(original.bookingCode()).orElseThrow());
    }

    @Test
    void changingCodeRemovesTheOldIndexAndAllowsItsReuse() {
        Appointment original = appointment(UUID.randomUUID(), "OLD");
        repository.save(original);
        Appointment updated = new Appointment(original.id(), "NEW", original.clientId(),
                original.slotId(), original.status());

        repository.save(updated);

        Assertions.assertTrue(repository.findByBookingCode("OLD").isEmpty());
        Assertions.assertEquals(updated, repository.findByBookingCode("NEW").orElseThrow());
        Appointment reused = appointment(UUID.randomUUID(), "OLD");
        repository.save(reused);
        Assertions.assertEquals(reused, repository.findByBookingCode("OLD").orElseThrow());
        Assertions.assertEquals(updated, repository.findById(original.id()).orElseThrow());
    }

    @Test
    void duplicateCodeOnInsertDoesNotChangeEitherIndex() {
        Appointment original = appointment(UUID.randomUUID(), "TAKEN");
        repository.save(original);
        Appointment duplicate = appointment(UUID.randomUUID(), "TAKEN");

        Assertions.assertThrows(IllegalArgumentException.class, () -> repository.save(duplicate));

        Assertions.assertEquals(List.of(original), repository.findAll());
        Assertions.assertTrue(repository.findById(duplicate.id()).isEmpty());
        Assertions.assertEquals(original, repository.findByBookingCode("TAKEN").orElseThrow());
    }

    @Test
    void duplicateCodeOnUpdatePreservesBothExistingRecordsAndIndexes() {
        Appointment first = appointment(UUID.randomUUID(), "FIRST");
        Appointment second = appointment(UUID.randomUUID(), "SECOND");
        repository.save(first);
        repository.save(second);
        Appointment invalid = new Appointment(second.id(), first.bookingCode(),
                second.clientId(), second.slotId(), second.status());

        Assertions.assertThrows(IllegalArgumentException.class, () -> repository.save(invalid));

        for (Appointment stored : List.of(first, second)) {
            Assertions.assertEquals(stored, repository.findById(stored.id()).orElseThrow());
            Assertions.assertEquals(stored,
                    repository.findByBookingCode(stored.bookingCode()).orElseThrow());
        }
        Assertions.assertEquals(Set.of(first, second), Set.copyOf(repository.findAll()));
    }

    @Test
    void deletionRemovesBothKeysAndAllowsCodeReuse() {
        Appointment removed = appointment(UUID.randomUUID(), "REUSE");
        Appointment retained = appointment(UUID.randomUUID(), "KEEP");
        repository.save(removed);
        repository.save(retained);

        Assertions.assertTrue(repository.deleteById(removed.id()));
        Assertions.assertFalse(repository.deleteById(removed.id()));
        Assertions.assertTrue(repository.findById(removed.id()).isEmpty());
        Assertions.assertTrue(repository.findByBookingCode("REUSE").isEmpty());
        Assertions.assertEquals(retained, repository.findByBookingCode("KEEP").orElseThrow());
        Assertions.assertEquals(List.of(retained), repository.findAll());
        Appointment reused = appointment(UUID.randomUUID(), "REUSE");
        repository.save(reused);
        Assertions.assertEquals(reused, repository.findByBookingCode("REUSE").orElseThrow());
    }

    @Test
    void returnedListIsAnImmutableSnapshot() {
        Appointment original = appointment(UUID.randomUUID(), "APT-1");
        repository.save(original);
        List<Appointment> snapshot = repository.findAll();

        Assertions.assertThrows(UnsupportedOperationException.class, snapshot::clear);
        repository.save(original.cancel());
        repository.deleteById(original.id());

        Assertions.assertEquals(List.of(original), snapshot);
        Assertions.assertTrue(repository.findAll().isEmpty());
    }

    @Test
    void missingKeysAreEmptyAndDeletingAnUnknownIdReturnsFalse() {
        Assertions.assertTrue(repository.findAll().isEmpty());
        Assertions.assertTrue(repository.findById(UUID.randomUUID()).isEmpty());
        Assertions.assertTrue(repository.findByBookingCode("UNKNOWN").isEmpty());
        Assertions.assertFalse(repository.deleteById(UUID.randomUUID()));
    }

    @Test
    void rejectsMissingRecordsAndKeys() {
        Assertions.assertThrows(NullPointerException.class, () -> repository.save(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findById(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findByBookingCode(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.deleteById(null));
    }

    private Appointment appointment(UUID id, String code) {
        return new Appointment(id, code, UUID.randomUUID(), UUID.randomUUID(),
                AppointmentStatus.CONFIRMED);
    }
}
