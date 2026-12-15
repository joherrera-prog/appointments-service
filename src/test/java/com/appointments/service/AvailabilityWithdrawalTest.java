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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AvailabilityWithdrawalTest {

    private InMemoryClientRepository clients;
    private InMemoryProfessionalRepository professionals;
    private InMemoryAvailabilitySlotRepository slots;
    private InMemoryAppointmentRepository appointments;
    private Clock clock;
    private AvailabilityService availability;
    private AppointmentService bookings;
    private Professional professional;
    private Client client;
    private AvailabilitySlot slot;

    @BeforeEach
    void setUp() {
        clients = new InMemoryClientRepository();
        professionals = new InMemoryProfessionalRepository();
        slots = new InMemoryAvailabilitySlotRepository();
        appointments = new InMemoryAppointmentRepository();
        clock = Clock.fixed(Instant.parse("2026-12-01T18:00:00Z"), ZoneId.of("UTC"));
        availability = newAvailabilityService();
        bookings = newAppointmentService();
        professional = professionals.save(new Professional(UUID.randomUUID(),
                "Tattoo artist", ZoneId.of("America/Mexico_City")));
        client = clients.save(new Client(UUID.randomUUID(), "Joe", "joe@example.com"));
        slot = availability.publish(professional.id(), professional.id(),
                ZonedDateTime.parse("2026-12-02T10:00:00-06:00[America/Mexico_City]"));
    }

    @Test
    void withdrawalRetainsTheSlotAndRemovesItFromPublicAvailability() {
        AvailabilitySlot withdrawn = availability.withdraw(professional.id(), slot.id());

        Assertions.assertEquals(slot.withdraw(), withdrawn);
        Assertions.assertEquals(List.of(withdrawn), slots.findAll());
        Assertions.assertEquals(withdrawn, slots.findById(slot.id()).orElseThrow());
        Assertions.assertTrue(slot.published());
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
        Assertions.assertTrue(appointments.findAll().isEmpty());
    }

    @Test
    void repeatedWithdrawalLeavesTheSameSlotUnpublished() {
        AvailabilitySlot first = availability.withdraw(professional.id(), slot.id());

        AvailabilitySlot repeated = availability.withdraw(professional.id(), slot.id());

        Assertions.assertEquals(first, repeated);
        Assertions.assertFalse(repeated.published());
        Assertions.assertEquals(List.of(first), slots.findAll());
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void unknownProfessionalIsRejectedWithoutChangingStoredData() {
        assertRejected(UUID.randomUUID(), slot.id(), "Professional does not exist.");
    }

    @Test
    void unknownSlotIsRejectedWithoutChangingStoredData() {
        assertRejected(professional.id(), UUID.randomUUID(), "Slot does not exist.");
    }

    @Test
    void anotherRegisteredProfessionalCannotWithdrawTheSlot() {
        Professional other = professionals.save(new Professional(UUID.randomUUID(),
                "Other artist", professional.timeZone()));
        assertRejected(other.id(), slot.id(), "Slot does not belong to this professional.");
    }

    @Test
    void confirmedBookingPreventsWithdrawalAndKeepsBothRecords() {
        bookings.book(client.id(), professional.id(), slot.id());
        assertRejected(professional.id(), slot.id(),
                "A slot with a confirmed appointment cannot be withdrawn.");
    }

    @Test
    void cancelledBookingAllowsWithdrawalWithoutLosingHistoryOrIndexes() {
        Appointment original = bookings.book(client.id(), professional.id(), slot.id());
        Appointment cancelled = bookings.cancel(client.id(), original.id());

        AvailabilitySlot withdrawn = availability.withdraw(professional.id(), slot.id());

        Assertions.assertEquals(slot.withdraw(), withdrawn);
        Assertions.assertEquals(List.of(cancelled), appointments.findAll());
        Assertions.assertEquals(cancelled, appointments.findById(original.id()).orElseThrow());
        Assertions.assertEquals(cancelled,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void confirmedBookingOnAnotherSlotDoesNotPreventThisWithdrawal() {
        AvailabilitySlot other = slots.save(new AvailabilitySlot(UUID.randomUUID(),
                professional.id(), slot.start().plusHours(1), true));
        Appointment retained = bookings.book(client.id(), professional.id(), other.id());

        AvailabilitySlot withdrawn = availability.withdraw(professional.id(), slot.id());

        Assertions.assertEquals(slot.withdraw(), withdrawn);
        Assertions.assertEquals(other, slots.findById(other.id()).orElseThrow());
        Assertions.assertEquals(List.of(retained), appointments.findAll());
        Assertions.assertEquals(retained,
                appointments.findByBookingCode(retained.bookingCode()).orElseThrow());
    }

    @Test
    void missingIdsAreRejectedWithoutChangingPublication() {
        Assertions.assertThrows(NullPointerException.class,
                () -> availability.withdraw(null, slot.id()));
        Assertions.assertThrows(NullPointerException.class,
                () -> availability.withdraw(professional.id(), null));
        Assertions.assertEquals(List.of(slot), slots.findAll());
        Assertions.assertTrue(appointments.findAll().isEmpty());
    }

    @Test
    void aWithdrawnSlotCannotReceiveANewBooking() {
        AvailabilitySlot withdrawn = availability.withdraw(professional.id(), slot.id());

        IllegalArgumentException exception = Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> bookings.book(client.id(), professional.id(), slot.id()));

        Assertions.assertEquals("Slot is not published.", exception.getMessage());
        Assertions.assertEquals(List.of(withdrawn), slots.findAll());
        Assertions.assertTrue(appointments.findAll().isEmpty());
    }

    @Test
    void republicationReusesTheWithdrawnIdAndRetainsCancelledHistory() {
        Appointment original = bookings.book(client.id(), professional.id(), slot.id());
        Appointment cancelled = bookings.cancel(client.id(), original.id());
        availability.withdraw(professional.id(), slot.id());

        AvailabilitySlot published = availability.publish(
                professional.id(), professional.id(), slot.start());

        Assertions.assertEquals(slot, published);
        Assertions.assertEquals(List.of(published), slots.findAll());
        Assertions.assertEquals(List.of(published), availability.findAvailable(professional.id()));
        Assertions.assertEquals(cancelled,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
    }

    @Test
    void withdrawalCompetingWithBookingCannotProduceAConfirmedUnpublishedSlot() throws Exception {
        AppointmentService otherBookings = newAppointmentService();
        List<Boolean> results = race(
                () -> availability.withdraw(professional.id(), slot.id()),
                "A slot with a confirmed appointment cannot be withdrawn.",
                () -> otherBookings.book(client.id(), professional.id(), slot.id()),
                "Slot is not published.");

        boolean withdrawn = results.get(0);
        AvailabilitySlot stored = slots.findById(slot.id()).orElseThrow();
        Assertions.assertEquals(!withdrawn, stored.published());
        Assertions.assertEquals(withdrawn ? 0 : 1, appointments.findAll().size());
        if (!withdrawn) {
            Appointment booked = appointments.findAll().get(0);
            Assertions.assertEquals(AppointmentStatus.CONFIRMED, booked.status());
            Assertions.assertEquals(slot.id(), booked.slotId());
            Assertions.assertEquals(booked,
                    appointments.findByBookingCode(booked.bookingCode()).orElseThrow());
        }
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void withdrawalCompetingWithReschedulingPreservesTheLosingOperationsState() throws Exception {
        Appointment original = bookings.book(client.id(), professional.id(), slot.id());
        AvailabilitySlot target = slots.save(new AvailabilitySlot(UUID.randomUUID(),
                professional.id(), slot.start().plusHours(1), true));
        AppointmentService otherBookings = newAppointmentService();
        List<Boolean> results = race(
                () -> availability.withdraw(professional.id(), target.id()),
                "A slot with a confirmed appointment cannot be withdrawn.",
                () -> otherBookings.reschedule(client.id(), original.id(), target.id()),
                "Slot is not published.");

        boolean withdrawn = results.get(0);
        Appointment stored = appointments.findById(original.id()).orElseThrow();
        Assertions.assertEquals(withdrawn ? original : original.reschedule(target.id()), stored);
        Assertions.assertEquals(stored,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        Assertions.assertEquals(!withdrawn, slots.findById(target.id()).orElseThrow().published());
        Assertions.assertEquals(1, appointments.findAll().size());
        Assertions.assertEquals(withdrawn ? List.of() : List.of(slot),
                availability.findAvailable(professional.id()));
    }

    @Test
    void simultaneousWithdrawalsRemainIdempotent() throws Exception {
        AvailabilityService other = newAvailabilityService();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<AvailabilitySlot> first = executor.submit(() -> {
                awaitStart(ready, start);
                return availability.withdraw(professional.id(), slot.id());
            });
            Future<AvailabilitySlot> second = executor.submit(() -> {
                awaitStart(ready, start);
                return other.withdraw(professional.id(), slot.id());
            });
            releaseWhenReady(ready, start);
            Assertions.assertEquals(slot.withdraw(), first.get(5, TimeUnit.SECONDS));
            Assertions.assertEquals(slot.withdraw(), second.get(5, TimeUnit.SECONDS));
        }
        Assertions.assertEquals(List.of(slot.withdraw()), slots.findAll());
        Assertions.assertTrue(appointments.findAll().isEmpty());
    }

    private void assertRejected(UUID professionalId, UUID slotId, String message) {
        Set<AvailabilitySlot> slotsBefore = Set.copyOf(slots.findAll());
        Set<Appointment> appointmentsBefore = Set.copyOf(appointments.findAll());
        List<AvailabilitySlot> availableBefore = availability.findAvailable(professional.id());
        IllegalArgumentException exception = Assertions.assertThrows(
                IllegalArgumentException.class, () -> availability.withdraw(professionalId, slotId));

        Assertions.assertEquals(message, exception.getMessage());
        Assertions.assertEquals(slotsBefore, Set.copyOf(slots.findAll()));
        Assertions.assertEquals(appointmentsBefore, Set.copyOf(appointments.findAll()));
        Assertions.assertEquals(availableBefore, availability.findAvailable(professional.id()));
        for (Appointment existing : appointmentsBefore) {
            Assertions.assertEquals(existing, appointments.findById(existing.id()).orElseThrow());
            Assertions.assertEquals(existing,
                    appointments.findByBookingCode(existing.bookingCode()).orElseThrow());
        }
    }

    private List<Boolean> race(Callable<?> first, String firstError,
            Callable<?> second, String secondError) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> firstResult = executor.submit(() -> attempt(first, firstError, ready, start));
            Future<Boolean> secondResult = executor.submit(
                    () -> attempt(second, secondError, ready, start));
            releaseWhenReady(ready, start);
            List<Boolean> results = List.of(firstResult.get(5, TimeUnit.SECONDS),
                    secondResult.get(5, TimeUnit.SECONDS));
            Assertions.assertNotEquals(results.get(0), results.get(1));
            return results;
        }
    }

    private boolean attempt(Callable<?> action, String expectedError,
            CountDownLatch ready, CountDownLatch start) throws Exception {
        awaitStart(ready, start);
        try {
            action.call();
            return true;
        } catch (IllegalArgumentException exception) {
            Assertions.assertEquals(expectedError, exception.getMessage());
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

    private AvailabilityService newAvailabilityService() {
        return new AvailabilityService(professionals, slots, appointments, clock);
    }

    private AppointmentService newAppointmentService() {
        return new AppointmentService(clients, professionals, slots, appointments, clock);
    }
}
