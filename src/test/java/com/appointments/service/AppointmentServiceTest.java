package com.appointments.service;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.domain.AvailabilitySlot;
import com.appointments.domain.Client;
import com.appointments.domain.Professional;
import com.appointments.repository.AppointmentRepository;
import com.appointments.repository.AvailabilitySlotRepository;
import com.appointments.repository.ClientRepository;
import com.appointments.repository.ProfessionalRepository;
import com.appointments.repository.memory.InMemoryAppointmentRepository;
import com.appointments.repository.memory.InMemoryAvailabilitySlotRepository;
import com.appointments.repository.memory.InMemoryClientRepository;
import com.appointments.repository.memory.InMemoryProfessionalRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AppointmentServiceTest {

    private ClientRepository clientRepository;
    private ProfessionalRepository professionalRepository;
    private Clock clock;
    private AppointmentRepository appointmentRepository;
    private AvailabilitySlotRepository slotRepository;
    private AppointmentService appointmentService;
    private AvailabilityService availabilityService;
    private Client client;
    private Professional professional;
    private AvailabilitySlot slot;

    @BeforeEach
    void setUp() {
        // Each test receives fresh repositories and independent data.
        clientRepository = new InMemoryClientRepository();
        professionalRepository =
                new InMemoryProfessionalRepository();
        slotRepository = new InMemoryAvailabilitySlotRepository();
        appointmentRepository = new InMemoryAppointmentRepository();

        // Keep "now" fixed so tests never depend on the real date.
        clock = Clock.fixed(
                Instant.parse("2026-12-01T18:00:00Z"), ZoneId.of("UTC"));

        appointmentService = new AppointmentService(
                clientRepository,
                professionalRepository,
                slotRepository,
                appointmentRepository,
                clock);

        availabilityService = new AvailabilityService(
                professionalRepository, slotRepository, appointmentRepository, clock);

        client = clientRepository.save(new Client(
                UUID.randomUUID(), "Joe", "joe@example.com"));

        professional = professionalRepository.save(new Professional(
                UUID.randomUUID(), "Tattoo artist", ZoneId.of("America/Mexico_City")));

        slot = slotRepository.save(new AvailabilitySlot(
                UUID.randomUUID(),
                professional.id(),
                ZonedDateTime.parse("2026-12-02T10:00:00-06:00"),
                true));
    }

    @Test
    void confirmsBookingAndRemovesTheSlotFromPublicAvailability() {
        Assertions.assertEquals(
                1, availabilityService.findAvailable(professional.id()).size());

        Appointment booked = appointmentService.book(
                client.id(), professional.id(), slot.id());

        Assertions.assertEquals(AppointmentStatus.CONFIRMED, booked.status());
        Assertions.assertEquals(client.id(), booked.clientId());
        Assertions.assertEquals(slot.id(), booked.slotId());

        Assertions.assertEquals(booked,
                appointmentRepository.findById(booked.id()).orElseThrow());

        Assertions.assertEquals(booked,
                appointmentRepository.findByBookingCode(booked.bookingCode()).orElseThrow());

        Assertions.assertTrue(
                availabilityService.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void rejectsAnOccupiedSlotWithoutChangingTheOriginalBooking() {
        Appointment original = appointmentService.book(
                client.id(), professional.id(), slot.id());

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> appointmentService.book(
                        client.id(), professional.id(), slot.id()));

        Assertions.assertEquals(List.of(original), appointmentRepository.findAll());

        Assertions.assertEquals(original,
                appointmentRepository.findByBookingCode(original.bookingCode()).orElseThrow());
    }

    @Test
    void rejectsAPastSlotWithoutCreatingAnAppointment() {
        AvailabilitySlot past = slotRepository.save(new AvailabilitySlot(
                UUID.randomUUID(),
                professional.id(),
                ZonedDateTime.parse("2026-12-01T10:00:00-06:00"),
                true));

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> appointmentService.book(
                        client.id(), professional.id(), past.id()));

        Assertions.assertTrue(appointmentRepository.findAll().isEmpty());
    }

    @Test
    void allowsOnlyOneOfTwoConcurrentBookingAttempts() throws Exception {
        // Wait until both workers are ready, then release them together.
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(
                    () -> attemptBooking(ready, start));
            Future<Boolean> second = executor.submit(
                    () -> attemptBooking(ready, start));

            try {
                Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                // Release workers even if the readiness assertion fails.
                start.countDown();
            }

            boolean firstSucceeded = first.get(5, TimeUnit.SECONDS);
            boolean secondSucceeded = second.get(5, TimeUnit.SECONDS);

            // One result must be true and the other false.
            Assertions.assertNotEquals(firstSucceeded, secondSucceeded);
        }

        Assertions.assertEquals(1, appointmentRepository.findAll().size());

        Assertions.assertEquals(AppointmentStatus.CONFIRMED,
                appointmentRepository.findAll().get(0).status());

        Assertions.assertTrue(
                availabilityService.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void rejectsUnknownClientWithoutChangingExistingData() {
        assertBookingRejected(UUID.randomUUID(), professional.id(), slot.id(),
                "Client does not exist.");
    }

    @Test
    void rejectsUnknownProfessionalWithoutChangingExistingData() {
        assertBookingRejected(client.id(), UUID.randomUUID(), slot.id(),
                "Professional does not exist.");
    }

    @Test
    void rejectsUnknownSlotWithoutChangingExistingData() {
        assertBookingRejected(client.id(), professional.id(), UUID.randomUUID(),
                "Slot does not exist.");
    }

    @Test
    void rejectsSlotOwnedByAnotherRegisteredProfessional() {
        Professional other = professionalRepository.save(new Professional(
                UUID.randomUUID(), "Other", professional.timeZone()));
        assertBookingRejected(client.id(), other.id(), slot.id(),
                "Slot does not belong to this professional.");
    }

    @Test
    void rejectsWithdrawnSlotWithoutChangingExistingData() {
        slotRepository.save(slot.withdraw());
        assertBookingRejected(client.id(), professional.id(), slot.id(),
                "Slot is not published.");
    }

    @Test
    void rejectsSlotStartingAtTheCurrentInstant() {
        AvailabilitySlot present = slotRepository.save(new AvailabilitySlot(
                UUID.randomUUID(), professional.id(),
                ZonedDateTime.ofInstant(clock.instant(), professional.timeZone()), true));
        assertBookingRejected(client.id(), professional.id(), present.id(),
                "Slot must start in the future.");
    }

    @Test
    void requiresAllBookingIdsBeforeCreatingAnyRecord() {
        Assertions.assertThrows(NullPointerException.class,
                () -> appointmentService.book(null, professional.id(), slot.id()));
        Assertions.assertThrows(NullPointerException.class,
                () -> appointmentService.book(client.id(), null, slot.id()));
        Assertions.assertThrows(NullPointerException.class,
                () -> appointmentService.book(client.id(), professional.id(), null));
        Assertions.assertTrue(appointmentRepository.findAll().isEmpty());
        Assertions.assertEquals(slot, slotRepository.findById(slot.id()).orElseThrow());
    }

    @Test
    void differentBookingsHaveDistinctIdsAndCodesAndKeepBothIndexes() {
        AvailabilitySlot later = slotRepository.save(new AvailabilitySlot(
                UUID.randomUUID(), professional.id(), slot.start().plusHours(1), true));
        Client other = clientRepository.save(new Client(
                UUID.randomUUID(), "Ana", "ana@example.com"));

        Appointment first = appointmentService.book(client.id(), professional.id(), slot.id());
        Appointment second = appointmentService.book(other.id(), professional.id(), later.id());

        Assertions.assertNotEquals(first.id(), second.id());
        Assertions.assertNotEquals(first.bookingCode(), second.bookingCode());
        Assertions.assertEquals(other.id(), second.clientId());
        Assertions.assertEquals(later.id(), second.slotId());
        for (Appointment saved : List.of(first, second)) {
            Assertions.assertEquals(AppointmentStatus.CONFIRMED, saved.status());
            Assertions.assertEquals(saved,
                    appointmentRepository.findById(saved.id()).orElseThrow());
            Assertions.assertEquals(saved,
                    appointmentRepository.findByBookingCode(saved.bookingCode()).orElseThrow());
        }
        Assertions.assertEquals(2, appointmentRepository.findAll().size());
        Assertions.assertTrue(availabilityService.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void cancelledBookingDoesNotOccupyItsSlotOrLoseItsBookingCode() {
        Appointment original = appointmentService.book(client.id(), professional.id(), slot.id());
        Appointment cancelled = appointmentRepository.save(original.cancel());

        Appointment replacement = appointmentService.book(
                client.id(), professional.id(), slot.id());

        Assertions.assertNotEquals(cancelled.id(), replacement.id());
        Assertions.assertNotEquals(cancelled.bookingCode(), replacement.bookingCode());
        Assertions.assertEquals(AppointmentStatus.CONFIRMED, replacement.status());
        Assertions.assertEquals(cancelled,
                appointmentRepository.findByBookingCode(cancelled.bookingCode()).orElseThrow());
        Assertions.assertEquals(2, appointmentRepository.findAll().size());
    }

    @Test
    void separateServicesSharingRepositoriesCannotDoubleBook() throws Exception {
        Client other = clientRepository.save(new Client(
                UUID.randomUUID(), "Ana", "ana@example.com"));
        AppointmentService otherService = new AppointmentService(clientRepository,
                professionalRepository, slotRepository, appointmentRepository, clock);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(
                    () -> attemptBooking(appointmentService, client.id(), ready, start));
            Future<Boolean> second = executor.submit(
                    () -> attemptBooking(otherService, other.id(), ready, start));
            try {
                Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            Assertions.assertNotEquals(first.get(5, TimeUnit.SECONDS),
                    second.get(5, TimeUnit.SECONDS));
        }

        Assertions.assertEquals(1, appointmentRepository.findAll().size());
        Appointment winner = appointmentRepository.findAll().get(0);
        Assertions.assertEquals(winner,
                appointmentRepository.findByBookingCode(winner.bookingCode()).orElseThrow());
        Assertions.assertTrue(availabilityService.findAvailable(professional.id()).isEmpty());
    }

    private void assertBookingRejected(
            UUID clientId, UUID professionalId, UUID slotId, String expectedMessage) {
        Appointment existing = appointmentRepository.save(new Appointment(
                UUID.randomUUID(), "EXISTING", client.id(), UUID.randomUUID(),
                AppointmentStatus.CONFIRMED));
        List<AvailabilitySlot> slotsBefore = slotRepository.findAll();

        IllegalArgumentException exception = Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> appointmentService.book(clientId, professionalId, slotId));

        Assertions.assertEquals(expectedMessage, exception.getMessage());
        Assertions.assertEquals(List.of(existing), appointmentRepository.findAll());
        Assertions.assertEquals(existing,
                appointmentRepository.findById(existing.id()).orElseThrow());
        Assertions.assertEquals(existing,
                appointmentRepository.findByBookingCode(existing.bookingCode()).orElseThrow());
        Assertions.assertEquals(slotsBefore, slotRepository.findAll());
    }

    private boolean attemptBooking(
            CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        return attemptBooking(appointmentService, client.id(), ready, start);
    }

    private boolean attemptBooking(
            AppointmentService service, UUID clientId,
            CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();

        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Booking attempts did not start in time.");
        }

        try {
            service.book(clientId, professional.id(), slot.id());
            return true;
        } catch (IllegalArgumentException exception) {
            Assertions.assertEquals("Slot is already booked.", exception.getMessage());
            return false;
        }
    }

}
