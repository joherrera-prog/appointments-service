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

class AppointmentReschedulingTest {

    private InMemoryClientRepository clients;
    private InMemoryProfessionalRepository professionals;
    private InMemoryAvailabilitySlotRepository slots;
    private InMemoryAppointmentRepository appointments;
    private AppointmentService service;
    private AvailabilityService availability;
    private Clock clock;
    private Client client;
    private Professional professional;
    private AvailabilitySlot originalSlot;
    private AvailabilitySlot target;
    private Appointment original;

    @BeforeEach
    void setUp() {
        clients = new InMemoryClientRepository();
        professionals = new InMemoryProfessionalRepository();
        slots = new InMemoryAvailabilitySlotRepository();
        appointments = new InMemoryAppointmentRepository();
        clock = Clock.fixed(Instant.parse("2026-12-01T18:00:00Z"), ZoneId.of("UTC"));
        service = newService();
        availability = new AvailabilityService(professionals, slots, appointments, clock);
        client = clients.save(new Client(UUID.randomUUID(), "Joe", "joe@example.com"));
        professional = professionals.save(new Professional(UUID.randomUUID(),
                "Tattoo artist", ZoneId.of("America/Mexico_City")));
        originalSlot = saveSlot(professional.id(),
                ZonedDateTime.parse("2026-12-02T10:00:00-06:00[America/Mexico_City]"), true);
        target = saveSlot(professional.id(), originalSlot.start().plusHours(2), true);
        original = service.book(client.id(), professional.id(), originalSlot.id());
    }

    @Test
    void successfulMovePreservesIdentityAndReleasesThePublishedOriginalSlot() {
        Appointment moved = service.reschedule(client.id(), original.id(), target.id());

        assertIdentityPreserved(original, moved);
        Assertions.assertEquals(target.id(), moved.slotId());
        Assertions.assertEquals(List.of(moved), appointments.findAll());
        Assertions.assertEquals(moved, appointments.findById(original.id()).orElseThrow());
        Assertions.assertEquals(moved,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        Assertions.assertEquals(List.of(originalSlot), availability.findAvailable(professional.id()));
        Assertions.assertEquals(originalSlot.id(), original.slotId());
        Assertions.assertEquals(originalSlot, slots.findById(originalSlot.id()).orElseThrow());
        Assertions.assertEquals(target, slots.findById(target.id()).orElseThrow());
    }

    @Test
    void unknownClientCannotMoveAnExistingAppointment() {
        assertRejected(UUID.randomUUID(), original.id(), target.id(), "Client does not exist.");
    }

    @Test
    void unknownAppointmentIsRejected() {
        assertRejected(client.id(), UUID.randomUUID(), target.id(), "Appointment does not exist.");
    }

    @Test
    void unknownTargetSlotIsRejected() {
        assertRejected(client.id(), original.id(), UUID.randomUUID(), "Slot does not exist.");
    }

    @Test
    void anotherRegisteredClientCannotMoveTheAppointment() {
        Client other = registerOtherClient();
        assertRejected(other.id(), original.id(), target.id(),
                "Appointment does not belong to this client.");
    }

    @Test
    void cancelledAppointmentCannotBeMoved() {
        appointments.save(original.cancel());
        assertRejected(client.id(), original.id(), target.id(),
                "Only confirmed appointments can be rescheduled.");
    }

    @Test
    void targetMustBelongToTheOriginalProfessional() {
        Professional other = professionals.save(new Professional(UUID.randomUUID(),
                "Other artist", professional.timeZone()));
        AvailabilitySlot wrongOwner = saveSlot(other.id(), target.start(), true);
        assertRejected(client.id(), original.id(), wrongOwner.id(),
                "Slot does not belong to this professional.");
    }

    @Test
    void withdrawnTargetIsRejected() {
        slots.save(target.withdraw());
        assertRejected(client.id(), original.id(), target.id(), "Slot is not published.");
    }

    @Test
    void pastTargetIsRejected() {
        AvailabilitySlot past = saveSlot(professional.id(), originalSlot.start().minusDays(2), true);
        assertRejected(client.id(), original.id(), past.id(), "Slot must start in the future.");
    }

    @Test
    void targetAtTheCurrentInstantIsRejected() {
        AvailabilitySlot present = saveSlot(professional.id(),
                ZonedDateTime.ofInstant(clock.instant(), professional.timeZone()), true);
        assertRejected(client.id(), original.id(), present.id(), "Slot must start in the future.");
    }

    @Test
    void occupiedTargetDoesNotChangeEitherExistingBooking() {
        Client other = registerOtherClient();
        service.book(other.id(), professional.id(), target.id());
        assertRejected(client.id(), original.id(), target.id(), "Slot is already booked.");
    }

    @Test
    void originalSlotIsNotAnAvailableReplacementForItself() {
        assertRejected(client.id(), original.id(), originalSlot.id(), "Slot is already booked.");
    }

    @Test
    void missingIdsAreRejectedWithoutChangingTheOriginalRecord() {
        Assertions.assertThrows(NullPointerException.class,
                () -> service.reschedule(null, original.id(), target.id()));
        Assertions.assertThrows(NullPointerException.class,
                () -> service.reschedule(client.id(), null, target.id()));
        Assertions.assertThrows(NullPointerException.class,
                () -> service.reschedule(client.id(), original.id(), null));
        Assertions.assertEquals(List.of(original), appointments.findAll());
        Assertions.assertEquals(original,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
    }

    @Test
    void movingFromAWithdrawnOriginalSlotDoesNotRepublishIt() {
        slots.save(originalSlot.withdraw());

        Appointment moved = service.reschedule(client.id(), original.id(), target.id());

        assertIdentityPreserved(original, moved);
        Assertions.assertEquals(target.id(), moved.slotId());
        Assertions.assertFalse(slots.findById(originalSlot.id()).orElseThrow().published());
        Assertions.assertTrue(availability.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void cancelledBookingAtTheTargetDoesNotPreventRescheduling() {
        Client other = registerOtherClient();
        Appointment cancelled = appointments.save(
                service.book(other.id(), professional.id(), target.id()).cancel());

        Appointment moved = service.reschedule(client.id(), original.id(), target.id());

        assertIdentityPreserved(original, moved);
        Assertions.assertEquals(target.id(), moved.slotId());
        Assertions.assertEquals(cancelled,
                appointments.findByBookingCode(cancelled.bookingCode()).orElseThrow());
        Assertions.assertEquals(2, appointments.findAll().size());
    }

    @Test
    void consecutiveMovesReuseTheSameAppointmentAndKeepTheBookingCodeIndex() {
        AvailabilitySlot third = saveSlot(professional.id(), target.start().plusHours(1), true);
        service.reschedule(client.id(), original.id(), target.id());

        Appointment latest = service.reschedule(client.id(), original.id(), third.id());

        assertIdentityPreserved(original, latest);
        Assertions.assertEquals(third.id(), latest.slotId());
        Assertions.assertEquals(List.of(latest), appointments.findAll());
        Assertions.assertEquals(latest,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        Assertions.assertEquals(List.of(originalSlot, target),
                availability.findAvailable(professional.id()));
    }

    @Test
    void competingMovesThroughSeparateServicesReserveTheTargetOnlyOnce() throws Exception {
        Client other = registerOtherClient();
        AvailabilitySlot otherSlot = saveSlot(
                professional.id(), originalSlot.start().plusHours(1), true);
        Appointment otherOriginal = service.book(other.id(), professional.id(), otherSlot.id());
        AppointmentService otherService = newService();

        List<Boolean> results = race(
                () -> service.reschedule(client.id(), original.id(), target.id()),
                () -> otherService.reschedule(other.id(), otherOriginal.id(), target.id()));

        for (int index = 0; index < 2; index++) {
            Appointment before = List.of(original, otherOriginal).get(index);
            Appointment after = appointments.findById(before.id()).orElseThrow();
            assertIdentityPreserved(before, after);
            Assertions.assertEquals(results.get(index) ? target.id() : before.slotId(), after.slotId());
            Assertions.assertEquals(after,
                    appointments.findByBookingCode(before.bookingCode()).orElseThrow());
        }
        Assertions.assertEquals(2, appointments.findAll().size());
        assertOneConfirmedBookingAtTarget();
        Assertions.assertEquals(1, availability.findAvailable(professional.id()).size());
    }

    @Test
    void aBookingAndARescheduleCompetingForTheSameSlotCannotBothSucceed() throws Exception {
        Client other = registerOtherClient();
        AppointmentService otherService = newService();

        List<Boolean> results = race(
                () -> service.reschedule(client.id(), original.id(), target.id()),
                () -> otherService.book(other.id(), professional.id(), target.id()));

        Appointment current = appointments.findById(original.id()).orElseThrow();
        assertIdentityPreserved(original, current);
        Assertions.assertEquals(results.get(0) ? target.id() : original.slotId(), current.slotId());
        Assertions.assertEquals(results.get(0) ? 1 : 2, appointments.findAll().size());
        Assertions.assertEquals(current,
                appointments.findByBookingCode(original.bookingCode()).orElseThrow());
        assertOneConfirmedBookingAtTarget();
    }

    private void assertRejected(UUID clientId, UUID appointmentId, UUID slotId, String message) {
        Set<Appointment> before = Set.copyOf(appointments.findAll());
        Set<AvailabilitySlot> slotsBefore = Set.copyOf(slots.findAll());
        List<AvailabilitySlot> availableBefore = availability.findAvailable(professional.id());

        IllegalArgumentException exception = Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> service.reschedule(clientId, appointmentId, slotId));

        Assertions.assertEquals(message, exception.getMessage());
        Assertions.assertEquals(before, Set.copyOf(appointments.findAll()));
        Assertions.assertEquals(slotsBefore, Set.copyOf(slots.findAll()));
        Assertions.assertEquals(availableBefore, availability.findAvailable(professional.id()));
        for (Appointment existing : before) {
            Assertions.assertEquals(existing, appointments.findById(existing.id()).orElseThrow());
            Assertions.assertEquals(existing,
                    appointments.findByBookingCode(existing.bookingCode()).orElseThrow());
        }
    }

    private void assertIdentityPreserved(Appointment before, Appointment after) {
        Assertions.assertEquals(before.id(), after.id());
        Assertions.assertEquals(before.bookingCode(), after.bookingCode());
        Assertions.assertEquals(before.clientId(), after.clientId());
        Assertions.assertEquals(AppointmentStatus.CONFIRMED, after.status());
    }

    private void assertOneConfirmedBookingAtTarget() {
        Assertions.assertEquals(1L, appointments.findAll().stream()
                .filter(appointment -> appointment.slotId().equals(target.id())
                        && appointment.status() == AppointmentStatus.CONFIRMED).count());
    }

    private List<Boolean> race(Callable<Appointment> first, Callable<Appointment> second)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> firstResult = executor.submit(() -> attempt(first, ready, start));
            Future<Boolean> secondResult = executor.submit(() -> attempt(second, ready, start));
            try {
                Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            List<Boolean> results = List.of(firstResult.get(5, TimeUnit.SECONDS),
                    secondResult.get(5, TimeUnit.SECONDS));
            Assertions.assertNotEquals(results.get(0), results.get(1));
            return results;
        }
    }

    private boolean attempt(Callable<Appointment> action, CountDownLatch ready, CountDownLatch start)
            throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Competing operations did not start in time.");
        }
        try {
            action.call();
            return true;
        } catch (IllegalArgumentException exception) {
            Assertions.assertEquals("Slot is already booked.", exception.getMessage());
            return false;
        }
    }

    private AppointmentService newService() {
        return new AppointmentService(clients, professionals, slots, appointments, clock);
    }

    private Client registerOtherClient() {
        return clients.save(new Client(UUID.randomUUID(), "Ana", "ana@example.com"));
    }

    private AvailabilitySlot saveSlot(UUID ownerId, ZonedDateTime start, boolean published) {
        return slots.save(new AvailabilitySlot(UUID.randomUUID(), ownerId, start, published));
    }
}
