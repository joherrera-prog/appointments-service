package com.appointments.service;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.domain.AvailabilitySlot;
import com.appointments.domain.Client;
import com.appointments.domain.Professional;
import com.appointments.repository.memory.InMemoryAppointmentRepository;
import com.appointments.repository.memory.InMemoryAvailabilitySlotRepository;
import com.appointments.repository.memory.InMemoryClientRepository;
import com.appointments.repository.memory.InMemoryProfessionalRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProfessionalCalendarDeletionTest {

    private InMemoryClientRepository clients;
    private InMemoryProfessionalRepository professionals;
    private InMemoryAvailabilitySlotRepository slots;
    private InMemoryAppointmentRepository appointments;
    private ProfessionalCalendarService calendar;
    private AppointmentService bookings;
    private AvailabilityService availability;
    private Client client;
    private Professional professional;
    private AvailabilitySlot slot;
    private Appointment original;

    @BeforeEach
    void setUp() {
        clients = new InMemoryClientRepository();
        professionals = new InMemoryProfessionalRepository();
        slots = new InMemoryAvailabilitySlotRepository();
        appointments = new InMemoryAppointmentRepository();
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T18:00:00Z"), ZoneId.of("UTC"));
        calendar = newCalendar();
        bookings = new AppointmentService(clients, professionals, slots, appointments, clock);
        availability = new AvailabilityService(professionals, slots, appointments, clock);
        client = clients.save(new Client(UUID.randomUUID(), "Joe", "joe@example.com"));
        professional = professionals.save(new Professional(UUID.randomUUID(),
                "Tattoo artist", ZoneId.of("America/Mexico_City")));
        slot = slots.save(new AvailabilitySlot(UUID.randomUUID(), professional.id(),
                ZonedDateTime.parse("2026-12-02T10:00:00-06:00[America/Mexico_City]"), true));
        original = bookings.book(client.id(), professional.id(), slot.id());
    }

    @Test
    void deletionRemovesBothIndexesAndAllListingsWhilePreservingRelatedEntities() {
        Appointment cancelled = cancelOriginal();
        List<AvailabilitySlot> availableBefore = availability.findAvailable(professional.id());

        Appointment deleted = calendar.deleteCancelled(professional.id(), original.id());

        Assertions.assertEquals(cancelled, deleted);
        assertRemoved(cancelled);
        Assertions.assertTrue(appointments.findAll().isEmpty());
        Assertions.assertTrue(bookings.findByClientId(client.id()).isEmpty());
        Assertions.assertTrue(calendar.findAppointments(professional.id(), null, null).isEmpty());
        Assertions.assertTrue(calendar.findAppointments(professional.id(), null,
                AppointmentStatus.CANCELLED).isEmpty());
        Assertions.assertEquals(availableBefore, availability.findAvailable(professional.id()));
        assertEntitiesRetained(slot);
    }

    @Test
    void confirmedAppointmentsCannotBeDeleted() {
        assertRejected(professional.id(), original.id(),
                "Only cancelled appointments can be deleted.");
    }

    @Test
    void unknownProfessionalCannotDeleteAnExistingCancelledRecord() {
        cancelOriginal();
        assertRejected(UUID.randomUUID(), original.id(), "Professional does not exist.");
    }

    @Test
    void unknownAppointmentIsRejected() {
        assertRejected(professional.id(), UUID.randomUUID(), "Appointment does not exist.");
    }

    @Test
    void anotherRegisteredProfessionalCannotDeleteTheCancelledRecord() {
        cancelOriginal();
        Professional other = professionals.save(new Professional(
                UUID.randomUUID(), "Other artist", professional.timeZone()));
        assertRejected(other.id(), original.id(),
                "Appointment does not belong to this professional's calendar.");
    }

    @Test
    void missingIdsAreRejectedWithoutRemovingAnyRecord() {
        cancelOriginal();
        Assertions.assertThrows(NullPointerException.class,
                () -> calendar.deleteCancelled(null, original.id()));
        Assertions.assertThrows(NullPointerException.class,
                () -> calendar.deleteCancelled(professional.id(), null));
        Assertions.assertEquals(List.of(original.cancel()), appointments.findAll());
        Assertions.assertEquals(original.cancel(),
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        assertEntitiesRetained(slot);
    }

    @Test
    void deletingOneRecordPreservesOtherConfirmedAndCancelledAppointments() {
        Appointment removed = cancelOriginal();
        AvailabilitySlot next = addSlot(1);
        Appointment confirmed = bookings.book(client.id(), professional.id(), next.id());
        AvailabilitySlot later = addSlot(2);
        Appointment cancelled = calendar.cancel(professional.id(),
                bookings.book(client.id(), professional.id(), later.id()).id());

        calendar.deleteCancelled(professional.id(), removed.id());

        assertRemoved(removed);
        Assertions.assertEquals(Set.of(confirmed, cancelled), Set.copyOf(appointments.findAll()));
        for (Appointment retained : List.of(confirmed, cancelled)) {
            Assertions.assertEquals(retained, appointments.findById(retained.id()).orElseThrow());
            Assertions.assertEquals(retained,
                    appointments.findByBookingCode(retained.bookingCode()).orElseThrow());
        }
        Assertions.assertEquals(List.of(slot, later), availability.findAvailable(professional.id()));
        Assertions.assertEquals(next, slots.findById(next.id()).orElseThrow());
        Assertions.assertEquals(later, slots.findById(later.id()).orElseThrow());
        assertEntitiesRetained(slot);
    }

    @Test
    void deletingHistoryDoesNotRepublishAWithdrawnSlot() {
        Appointment cancelled = cancelOriginal();
        AvailabilitySlot withdrawn = availability.withdraw(professional.id(), slot.id());

        calendar.deleteCancelled(professional.id(), cancelled.id());

        assertRemoved(cancelled);
        assertEntitiesRetained(withdrawn);
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void deletingOldHistoryDoesNotRemoveTheReplacementBookingOnTheSameSlot() {
        Appointment cancelled = cancelOriginal();
        Client other = clients.save(new Client(UUID.randomUUID(), "Ana", "ana@example.com"));
        Appointment replacement = bookings.book(other.id(), professional.id(), slot.id());

        calendar.deleteCancelled(professional.id(), cancelled.id());

        assertRemoved(cancelled);
        Assertions.assertEquals(List.of(replacement), appointments.findAll());
        Assertions.assertEquals(replacement,
                appointments.findByBookingCode(replacement.bookingCode()).orElseThrow());
        Assertions.assertEquals(replacement, appointments.findById(replacement.id()).orElseThrow());
        Assertions.assertEquals(other, clients.findById(other.id()).orElseThrow());
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
        assertEntitiesRetained(slot);
    }

    @Test
    void deletionAfterReschedulingPreservesBothTheOriginalAndCurrentSlots() {
        AvailabilitySlot next = addSlot(1);
        bookings.reschedule(client.id(), original.id(), next.id());
        Appointment cancelled = cancelOriginal();

        Appointment deleted = calendar.deleteCancelled(professional.id(), cancelled.id());

        Assertions.assertEquals(next.id(), deleted.slotId());
        assertRemoved(cancelled);
        Assertions.assertEquals(List.of(slot, next), availability.findAvailable(professional.id()));
        Assertions.assertEquals(next, slots.findById(next.id()).orElseThrow());
        assertEntitiesRetained(slot);
    }

    @Test
    void deletingTheSameAppointmentAgainReportsThatItNoLongerExists() {
        Appointment cancelled = cancelOriginal();
        calendar.deleteCancelled(professional.id(), cancelled.id());

        assertRejected(professional.id(), cancelled.id(), "Appointment does not exist.");
        assertRemoved(cancelled);
    }

    @Test
    void missingReferencedSlotPreventsDeletionAndPreservesBothIndexes() {
        Appointment broken = appointments.save(new Appointment(original.id(), original.bookingCode(),
                client.id(), UUID.randomUUID(), AppointmentStatus.CANCELLED));

        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
                () -> calendar.deleteCancelled(professional.id(), broken.id()));

        Assertions.assertEquals("Appointment slot does not exist.", exception.getMessage());
        Assertions.assertEquals(List.of(broken), appointments.findAll());
        Assertions.assertEquals(broken, appointments.findById(broken.id()).orElseThrow());
        Assertions.assertEquals(broken,
                appointments.findByBookingCode(broken.bookingCode()).orElseThrow());
        assertEntitiesRetained(slot);
    }

    @Test
    void concurrentDeletionsRemoveTheRecordExactlyOnce() throws Exception {
        Appointment cancelled = cancelOriginal();
        ProfessionalCalendarService other = newCalendar();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(() -> deleteAttempt(calendar, ready, start));
            Future<Boolean> second = executor.submit(() -> deleteAttempt(other, ready, start));
            releaseWhenReady(ready, start);
            Assertions.assertNotEquals(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS));
        }
        assertRemoved(cancelled);
        Assertions.assertTrue(appointments.findAll().isEmpty());
        assertEntitiesRetained(slot);
    }

    @Test
    void cancellationCompetingWithDeletionCannotDeleteAStillConfirmedRecord() throws Exception {
        ProfessionalCalendarService other = newCalendar();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        boolean deleted;
        Appointment cancelled;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> deletion = executor.submit(() -> {
                awaitStart(ready, start);
                try {
                    calendar.deleteCancelled(professional.id(), original.id());
                    return true;
                } catch (IllegalArgumentException exception) {
                    Assertions.assertEquals("Only cancelled appointments can be deleted.",
                            exception.getMessage());
                    return false;
                }
            });
            Future<Appointment> cancellation = executor.submit(() -> {
                awaitStart(ready, start);
                return other.cancel(professional.id(), original.id());
            });
            releaseWhenReady(ready, start);
            deleted = deletion.get(5, TimeUnit.SECONDS);
            cancelled = cancellation.get(5, TimeUnit.SECONDS);
        }
        Assertions.assertEquals(AppointmentStatus.CANCELLED, cancelled.status());
        if (deleted) {
            assertRemoved(cancelled);
            Assertions.assertTrue(appointments.findAll().isEmpty());
        } else {
            Assertions.assertEquals(List.of(cancelled), appointments.findAll());
            Assertions.assertEquals(cancelled,
                    appointments.findByBookingCode(cancelled.bookingCode()).orElseThrow());
        }
        Assertions.assertEquals(List.of(slot), availability.findAvailable(professional.id()));
        assertEntitiesRetained(slot);
    }

    @Test
    void deletionCompetingWithNewBookingDoesNotRemoveTheNewRecordsIndexes() throws Exception {
        Appointment cancelled = cancelOriginal();
        Client other = clients.save(new Client(UUID.randomUUID(), "Ana", "ana@example.com"));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Appointment replacement;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Appointment> deletion = executor.submit(() -> {
                awaitStart(ready, start);
                return calendar.deleteCancelled(professional.id(), cancelled.id());
            });
            Future<Appointment> booking = executor.submit(() -> {
                awaitStart(ready, start);
                return bookings.book(other.id(), professional.id(), slot.id());
            });
            releaseWhenReady(ready, start);
            Assertions.assertEquals(cancelled, deletion.get(5, TimeUnit.SECONDS));
            replacement = booking.get(5, TimeUnit.SECONDS);
        }
        assertRemoved(cancelled);
        Assertions.assertEquals(List.of(replacement), appointments.findAll());
        Assertions.assertEquals(replacement,
                appointments.findByBookingCode(replacement.bookingCode()).orElseThrow());
        Assertions.assertEquals(replacement, appointments.findById(replacement.id()).orElseThrow());
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
        assertEntitiesRetained(slot);
    }

    private void assertRemoved(Appointment removed) {
        Assertions.assertTrue(appointments.findById(removed.id()).isEmpty());
        Assertions.assertTrue(appointments.findByBookingCode(removed.bookingCode()).isEmpty());
        Assertions.assertTrue(bookings.findByClientId(removed.clientId()).stream()
                .noneMatch(entry -> entry.id().equals(removed.id())));
        Assertions.assertTrue(calendar.findAppointments(professional.id(), null, null).stream()
                .noneMatch(entry -> entry.id().equals(removed.id())));
        AvailabilitySlot current = slots.findById(removed.slotId()).orElseThrow();
        LocalDate date = current.start().withZoneSameInstant(professional.timeZone()).toLocalDate();
        Assertions.assertTrue(calendar.findAppointments(professional.id(), date,
                AppointmentStatus.CANCELLED).stream().noneMatch(entry -> entry.id().equals(removed.id())));
    }

    private void assertEntitiesRetained(AvailabilitySlot expectedSlot) {
        Assertions.assertEquals(client, clients.findById(client.id()).orElseThrow());
        Assertions.assertEquals(professional, professionals.findById(professional.id()).orElseThrow());
        Assertions.assertEquals(expectedSlot, slots.findById(expectedSlot.id()).orElseThrow());
    }

    private void assertRejected(UUID professionalId, UUID appointmentId, String message) {
        Set<Appointment> before = Set.copyOf(appointments.findAll());
        Set<AvailabilitySlot> slotsBefore = Set.copyOf(slots.findAll());
        IllegalArgumentException exception = Assertions.assertThrows(IllegalArgumentException.class,
                () -> calendar.deleteCancelled(professionalId, appointmentId));

        Assertions.assertEquals(message, exception.getMessage());
        Assertions.assertEquals(before, Set.copyOf(appointments.findAll()));
        Assertions.assertEquals(slotsBefore, Set.copyOf(slots.findAll()));
        for (Appointment retained : before) {
            Assertions.assertEquals(retained, appointments.findById(retained.id()).orElseThrow());
            Assertions.assertEquals(retained,
                    appointments.findByBookingCode(retained.bookingCode()).orElseThrow());
        }
        assertEntitiesRetained(slots.findById(slot.id()).orElseThrow());
    }

    private boolean deleteAttempt(ProfessionalCalendarService current,
            CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        awaitStart(ready, start);
        try {
            current.deleteCancelled(professional.id(), original.id());
            return true;
        } catch (IllegalArgumentException exception) {
            Assertions.assertEquals("Appointment does not exist.", exception.getMessage());
            return false;
        }
    }

    private void awaitStart(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Competing operations did not start in time.");
        }
    }

    private void releaseWhenReady(CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        try {
            Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
        } finally {
            start.countDown();
        }
    }

    private Appointment cancelOriginal() {
        return calendar.cancel(professional.id(), original.id());
    }

    private ProfessionalCalendarService newCalendar() {
        return new ProfessionalCalendarService(clients, professionals, slots, appointments);
    }

    private AvailabilitySlot addSlot(int hours) {
        return slots.save(new AvailabilitySlot(UUID.randomUUID(), professional.id(),
                slot.start().plusHours(hours), true));
    }
}
