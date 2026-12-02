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

class ProfessionalCalendarCancellationTest {

    private InMemoryClientRepository clients;
    private InMemoryProfessionalRepository professionals;
    private InMemoryAvailabilitySlotRepository slots;
    private InMemoryAppointmentRepository appointments;
    private Clock clock;
    private AppointmentService service;
    private ProfessionalCalendarService calendar;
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
        clock = Clock.fixed(Instant.parse("2026-12-01T18:00:00Z"), ZoneId.of("UTC"));
        service = newService(clock);
        calendar = newProfessionalService();
        availability = new AvailabilityService(professionals, slots, appointments, clock);
        client = clients.save(new Client(UUID.randomUUID(), "Joe", "joe@example.com"));
        professional = professionals.save(new Professional(UUID.randomUUID(),
                "Tattoo artist", ZoneId.of("America/Mexico_City")));
        slot = slots.save(new AvailabilitySlot(UUID.randomUUID(), professional.id(),
                ZonedDateTime.parse("2026-12-02T10:00:00-06:00[America/Mexico_City]"), true));
        original = service.book(client.id(), professional.id(), slot.id());
    }

    @Test
    void cancellationRetainsIdentityAndHistoryAndReleasesTheFuturePublishedSlot() {
        Appointment cancelled = calendar.cancel(professional.id(), original.id());

        Assertions.assertEquals(original.cancel(), cancelled);
        Assertions.assertEquals(List.of(cancelled), appointments.findAll());
        Assertions.assertEquals(cancelled, appointments.findById(original.id()).orElseThrow());
        Assertions.assertEquals(cancelled,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        Assertions.assertEquals(List.of(slot), availability.findAvailable(professional.id()));
        Assertions.assertEquals(slot, slots.findById(slot.id()).orElseThrow());
        Assertions.assertEquals(AppointmentStatus.CONFIRMED, original.status());
        Assertions.assertEquals(AppointmentStatus.CANCELLED,
                service.findByClientId(client.id()).get(0).status());
        Assertions.assertEquals(AppointmentStatus.CANCELLED,
                calendar.findAppointments(professional.id(), null, null).get(0).status());
    }

    @Test
    void repeatingCancellationLeavesTheCancelledRecordUnchanged() {
        Appointment first = calendar.cancel(professional.id(), original.id());

        Appointment repeated = calendar.cancel(professional.id(), original.id());

        Assertions.assertEquals(first, repeated);
        Assertions.assertEquals(List.of(first), appointments.findAll());
        Assertions.assertEquals(first,
                appointments.findByBookingCode(first.bookingCode()).orElseThrow());
        Assertions.assertEquals(List.of(slot), availability.findAvailable(professional.id()));
    }

    @Test
    void unknownProfessionalIsRejectedWithoutChangingStoredData() {
        assertRejected(UUID.randomUUID(), original.id(), "Professional does not exist.");
    }

    @Test
    void unknownAppointmentIsRejectedWithoutChangingStoredData() {
        assertRejected(professional.id(), UUID.randomUUID(), "Appointment does not exist.");
    }

    @Test
    void anotherRegisteredProfessionalCannotCancelTheAppointment() {
        Professional other = registerOtherProfessional();
        assertRejected(other.id(), original.id(), "Appointment does not belong to this professional's calendar.");
    }

    @Test
    void ownershipIsStillRequiredForAnAlreadyCancelledAppointment() {
        calendar.cancel(professional.id(), original.id());
        Professional other = registerOtherProfessional();
        assertRejected(other.id(), original.id(), "Appointment does not belong to this professional's calendar.");
    }

    @Test
    void missingIdsAreRejectedWithoutChangingTheBooking() {
        Assertions.assertThrows(NullPointerException.class,
                () -> calendar.cancel(null, original.id()));
        Assertions.assertThrows(NullPointerException.class,
                () -> calendar.cancel(professional.id(), null));
        Assertions.assertEquals(List.of(original), appointments.findAll());
        Assertions.assertEquals(original,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
    }

    @Test
    void releasedSlotCanBeWithdrawnAndRepeatedCancellationDoesNotRepublishIt() {
        Appointment first = calendar.cancel(professional.id(), original.id());
        availability.withdraw(professional.id(), slot.id());

        Appointment cancelled = calendar.cancel(professional.id(), original.id());

        Assertions.assertEquals(first, cancelled);
        Assertions.assertFalse(slots.findById(slot.id()).orElseThrow().published());
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void cancellingAPastAppointmentDoesNotMakeItsPastSlotAvailable() {
        Clock laterClock = Clock.fixed(slot.end().toInstant(), ZoneId.of("UTC"));
        AvailabilityService laterAvailability = new AvailabilityService(
                professionals, slots, appointments, laterClock);

        Appointment cancelled = calendar.cancel(professional.id(), original.id());

        Assertions.assertEquals(original.cancel(), cancelled);
        Assertions.assertTrue(laterAvailability.findAvailable(professional.id()).isEmpty());
        Assertions.assertEquals(slot, slots.findById(slot.id()).orElseThrow());
    }

    @Test
    void repeatedCancellationDoesNotReleaseAnotherClientsReplacementBooking() {
        Appointment cancelled = calendar.cancel(professional.id(), original.id());
        Client other = registerOtherClient();
        Appointment replacement = service.book(other.id(), professional.id(), slot.id());

        Appointment repeated = calendar.cancel(professional.id(), original.id());

        Assertions.assertEquals(cancelled, repeated);
        Assertions.assertEquals(Set.of(cancelled, replacement), Set.copyOf(appointments.findAll()));
        Assertions.assertEquals(replacement,
                appointments.findByBookingCode(replacement.bookingCode()).orElseThrow());
        Assertions.assertEquals(replacement, appointments.findById(replacement.id()).orElseThrow());
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void cancellingAfterReschedulingRetainsTheMostRecentSlot() {
        AvailabilitySlot next = addFutureSlot();
        Appointment moved = service.reschedule(client.id(), original.id(), next.id());

        Appointment cancelled = calendar.cancel(professional.id(), original.id());

        Assertions.assertEquals(moved.cancel(), cancelled);
        Assertions.assertEquals(next.id(), cancelled.slotId());
        Assertions.assertEquals(List.of(slot, next), availability.findAvailable(professional.id()));
        Assertions.assertEquals(cancelled,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
    }

    @Test
    void cancellationLeavesOtherAppointmentsConfirmedAndOccupied() {
        AvailabilitySlot next = addFutureSlot();
        Appointment retained = service.book(client.id(), professional.id(), next.id());

        Appointment cancelled = calendar.cancel(professional.id(), original.id());

        Assertions.assertEquals(Set.of(cancelled, retained), Set.copyOf(appointments.findAll()));
        Assertions.assertEquals(retained, appointments.findById(retained.id()).orElseThrow());
        Assertions.assertEquals(retained,
                appointments.findByBookingCode(retained.bookingCode()).orElseThrow());
        Assertions.assertEquals(List.of(slot), availability.findAvailable(professional.id()));
    }

    @Test
    void professionalAndClientCancellationsRemainIdempotentWhenConcurrent() throws Exception {
        AppointmentService otherService = newService(clock);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Appointment> first = executor.submit(() -> {
                awaitStart(ready, start);
                return calendar.cancel(professional.id(), original.id());
            });
            Future<Appointment> second = executor.submit(() -> {
                awaitStart(ready, start);
                return otherService.cancel(client.id(), original.id());
            });
            releaseWhenReady(ready, start);
            Assertions.assertEquals(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS));
        }
        Assertions.assertEquals(List.of(original.cancel()), appointments.findAll());
        Assertions.assertEquals(original.cancel(),
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        Assertions.assertEquals(List.of(slot), availability.findAvailable(professional.id()));
    }

    @Test
    void cancellationCompetingWithReschedulingCannotRestoreAConfirmedAppointment() throws Exception {
        AvailabilitySlot next = addFutureSlot();
        AppointmentService otherService = newService(clock);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Appointment cancelled;
        boolean moved;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Appointment> cancellation = executor.submit(() -> {
                awaitStart(ready, start);
                return calendar.cancel(professional.id(), original.id());
            });
            Future<Boolean> rescheduling = executor.submit(() -> {
                awaitStart(ready, start);
                try {
                    otherService.reschedule(client.id(), original.id(), next.id());
                    return true;
                } catch (IllegalArgumentException exception) {
                    Assertions.assertEquals("Only confirmed appointments can be rescheduled.",
                            exception.getMessage());
                    return false;
                }
            });
            releaseWhenReady(ready, start);
            cancelled = cancellation.get(5, TimeUnit.SECONDS);
            moved = rescheduling.get(5, TimeUnit.SECONDS);
        }

        Assertions.assertEquals(AppointmentStatus.CANCELLED, cancelled.status());
        Assertions.assertEquals(moved ? next.id() : slot.id(), cancelled.slotId());
        Assertions.assertEquals(original.id(), cancelled.id());
        Assertions.assertEquals(original.bookingCode(), cancelled.bookingCode());
        Assertions.assertEquals(List.of(cancelled), appointments.findAll());
        Assertions.assertEquals(cancelled,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        Assertions.assertEquals(List.of(slot, next), availability.findAvailable(professional.id()));
    }

    @Test
    void missingReferencedSlotProducesAnExplicitConsistencyErrorWithoutChangingTheRecord() {
        Appointment broken = appointments.save(new Appointment(original.id(), original.bookingCode(),
                original.clientId(), UUID.randomUUID(), AppointmentStatus.CONFIRMED));

        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
                () -> calendar.cancel(professional.id(), broken.id()));

        Assertions.assertEquals("Appointment slot does not exist.", exception.getMessage());
        Assertions.assertEquals(List.of(broken), appointments.findAll());
        Assertions.assertEquals(broken,
                appointments.findByBookingCode(broken.bookingCode()).orElseThrow());
    }

    private void assertRejected(UUID professionalId, UUID appointmentId, String message) {
        Set<Appointment> before = Set.copyOf(appointments.findAll());
        List<AvailabilitySlot> availableBefore = availability.findAvailable(professional.id());
        IllegalArgumentException exception = Assertions.assertThrows(
                IllegalArgumentException.class, () -> calendar.cancel(professionalId, appointmentId));

        Assertions.assertEquals(message, exception.getMessage());
        Assertions.assertEquals(before, Set.copyOf(appointments.findAll()));
        Assertions.assertEquals(availableBefore, availability.findAvailable(professional.id()));
        for (Appointment existing : before) {
            Assertions.assertEquals(existing, appointments.findById(existing.id()).orElseThrow());
            Assertions.assertEquals(existing,
                    appointments.findByBookingCode(existing.bookingCode()).orElseThrow());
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

    private ProfessionalCalendarService newProfessionalService() {
        return new ProfessionalCalendarService(clients, professionals, slots, appointments);
    }

    private Professional registerOtherProfessional() {
        return professionals.save(new Professional(
                UUID.randomUUID(), "Other artist", professional.timeZone()));
    }

    private AppointmentService newService(Clock currentClock) {
        return new AppointmentService(clients, professionals, slots, appointments, currentClock);
    }

    private Client registerOtherClient() {
        return clients.save(new Client(UUID.randomUUID(), "Ana", "ana@example.com"));
    }

    private AvailabilitySlot addFutureSlot() {
        return slots.save(new AvailabilitySlot(UUID.randomUUID(), professional.id(),
                slot.start().plusHours(1), true));
    }
}
