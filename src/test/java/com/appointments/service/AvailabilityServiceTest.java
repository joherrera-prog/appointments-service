package com.appointments.service;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.domain.AvailabilitySlot;
import com.appointments.domain.Professional;
import com.appointments.repository.AppointmentRepository;
import com.appointments.repository.AvailabilitySlotRepository;
import com.appointments.repository.ProfessionalRepository;
import com.appointments.repository.memory.InMemoryAppointmentRepository;
import com.appointments.repository.memory.InMemoryAvailabilitySlotRepository;
import com.appointments.repository.memory.InMemoryProfessionalRepository;
import java.time.Clock;
import java.time.Duration;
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

class AvailabilityServiceTest {

    private Clock clock;
    private ProfessionalRepository professionalRepository;
    private AvailabilitySlotRepository slotRepository;
    private AppointmentRepository appointmentRepository;
    private AvailabilityService availabilityService;
    private Professional professional;
    private ZonedDateTime futureStart;

    @BeforeEach
    void setUp() {
        professionalRepository = new InMemoryProfessionalRepository();
        slotRepository = new InMemoryAvailabilitySlotRepository();
        appointmentRepository = new InMemoryAppointmentRepository();

        clock = Clock.fixed(
                Instant.parse("2026-12-01T18:00:00Z"), ZoneId.of("UTC"));
        availabilityService = new AvailabilityService(
                professionalRepository, slotRepository, appointmentRepository, clock);

        professional = professionalRepository.save(new Professional(
                UUID.randomUUID(), "Tattoo artist", ZoneId.of("America/Mexico_City")));
        futureStart = ZonedDateTime.parse(
                "2026-12-02T10:00:00-06:00[America/Mexico_City]");
    }

    @Test
    void publishesAOneHourSlotInTheProfessionalTimeZone() {
        ZonedDateTime utcStart = futureStart.withZoneSameInstant(ZoneId.of("UTC"));

        AvailabilitySlot published = availabilityService.publish(
                professional.id(), professional.id(), utcStart);

        Assertions.assertTrue(published.published());
        Assertions.assertEquals(professional.id(), published.professionalId());
        Assertions.assertEquals(futureStart, published.start());
        Assertions.assertEquals(Duration.ofHours(1),
                Duration.between(published.start(), published.end()));
        Assertions.assertEquals(professional.timeZone(), published.end().getZone());
        Assertions.assertEquals(published,
                slotRepository.findById(published.id()).orElseThrow());
        Assertions.assertEquals(List.of(published),
                availabilityService.findAvailable(professional.id()));
    }

    @Test
    void rejectsAnUnknownProfessionalWithoutChangingAvailability() {
        availabilityService.publish(professional.id(), professional.id(), futureStart);
        UUID unknownId = UUID.randomUUID();

        assertPublicationRejected(unknownId, unknownId, futureStart.plusHours(1));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> availabilityService.findAvailable(unknownId));
    }

    @Test
    void rejectsPublicationInAnotherProfessionalsCalendar() {
        availabilityService.publish(professional.id(), professional.id(), futureStart);
        Professional other = professionalRepository.save(new Professional(
                UUID.randomUUID(), "Other artist", professional.timeZone()));

        assertPublicationRejected(
                other.id(), professional.id(), futureStart.plusHours(1));
    }

    @Test
    void rejectsPastPresentAndOffHourStartsWithoutChangingAvailability() {
        availabilityService.publish(professional.id(), professional.id(), futureStart);

        List<ZonedDateTime> invalidStarts = List.of(
                futureStart.minusDays(1),
                futureStart.minusDays(1).plusHours(2),
                futureStart.plusMinutes(30),
                futureStart.plusSeconds(1),
                futureStart.plusNanos(1));

        for (ZonedDateTime invalidStart : invalidStarts) {
            assertPublicationRejected(professional.id(), professional.id(), invalidStart);
        }
    }

    @Test
    void rejectsDuplicateInstantsEvenWhenExpressedInDifferentZones() {
        availabilityService.publish(professional.id(), professional.id(), futureStart);
        ZonedDateTime sameInstant = futureStart.withZoneSameInstant(ZoneId.of("UTC"));

        assertPublicationRejected(professional.id(), professional.id(), sameInstant);
    }

    @Test
    void republishesAWithdrawnSlotWithoutChangingItsId() {
        AvailabilitySlot original = availabilityService.publish(
                professional.id(), professional.id(), futureStart);
        slotRepository.save(original.withdraw());

        AvailabilitySlot republished = availabilityService.publish(
                professional.id(), professional.id(), futureStart);

        Assertions.assertEquals(original.id(), republished.id());
        Assertions.assertTrue(republished.published());
        Assertions.assertEquals(1, slotRepository.findAll().size());
        Assertions.assertEquals(List.of(republished),
                availabilityService.findAvailable(professional.id()));
    }

    @Test
    void listsOnlyAvailableSlotsForTheSelectedProfessionalInTimeOrder() {
        // Prepare mixed data directly to test the availability query independently.
        AvailabilitySlot later = storeSlot(professional, futureStart.plusHours(1), true);
        AvailabilitySlot earlier = storeSlot(professional,
                futureStart.withZoneSameInstant(ZoneId.of("UTC")), true);
        storeSlot(professional, futureStart.plusHours(2), false);
        storeSlot(professional, futureStart.minusDays(1), true);
        storeSlot(professional, futureStart.minusDays(1).plusHours(2), true);
        AvailabilitySlot occupied = storeSlot(
                professional, futureStart.plusHours(3), true);
        AvailabilitySlot cancelled = storeSlot(
                professional, futureStart.plusHours(4), true);

        Professional other = professionalRepository.save(new Professional(
                UUID.randomUUID(), "Other artist", professional.timeZone()));
        storeSlot(other, futureStart, true);

        appointmentRepository.save(new Appointment(
                UUID.randomUUID(), "BOOKED", UUID.randomUUID(),
                occupied.id(), AppointmentStatus.CONFIRMED));
        appointmentRepository.save(new Appointment(
                UUID.randomUUID(), "CANCELLED", UUID.randomUUID(),
                cancelled.id(), AppointmentStatus.CANCELLED));

        List<AvailabilitySlot> available = availabilityService.findAvailable(professional.id());

        Assertions.assertEquals(List.of(earlier.id(), later.id(), cancelled.id()),
                available.stream().map(slot -> slot.id()).toList());
        Assertions.assertEquals(futureStart, available.get(0).start());
        Assertions.assertEquals(earlier,
                slotRepository.findById(earlier.id()).orElseThrow());
        for (AvailabilitySlot slot : available) {
            Assertions.assertEquals(professional.timeZone(), slot.start().getZone());
            Assertions.assertEquals(professional.timeZone(), slot.end().getZone());
        }
    }

    @Test
    void returnsAnEmptyListWhenThereAreNoSlots() {
        Assertions.assertTrue(
                availabilityService.findAvailable(professional.id()).isEmpty());
    }

    @Test
    void differentProfessionalsCanPublishTheSameInstant() {
        Professional other = professionalRepository.save(new Professional(
                UUID.randomUUID(), "Other", professional.timeZone()));
        AvailabilitySlot first = availabilityService.publish(
                professional.id(), professional.id(), futureStart);
        AvailabilitySlot second = availabilityService.publish(other.id(), other.id(), futureStart);

        Assertions.assertNotEquals(first.id(), second.id());
        Assertions.assertEquals(List.of(first), availabilityService.findAvailable(professional.id()));
        Assertions.assertEquals(List.of(second), availabilityService.findAvailable(other.id()));
    }

    @Test
    void validatesTheHourInTheProfessionalZoneIncludingFractionalOffsets() {
        Professional other = professionalRepository.save(new Professional(
                UUID.randomUUID(), "Nepal artist", ZoneId.of("Asia/Kathmandu")));
        ZonedDateTime utcStart = ZonedDateTime.parse("2026-12-02T04:15:00Z");

        AvailabilitySlot published = availabilityService.publish(other.id(), other.id(), utcStart);

        Assertions.assertEquals(ZonedDateTime.parse(
                "2026-12-02T10:00:00+05:45[Asia/Kathmandu]"), published.start());
        assertPublicationRejected(other.id(), other.id(), utcStart.plusMinutes(45));
    }

    @Test
    void repeatedLocalHourDuringDaylightSavingRepresentsTwoDistinctSlots() {
        Professional other = professionalRepository.save(new Professional(
                UUID.randomUUID(), "New York artist", ZoneId.of("America/New_York")));
        ZonedDateTime firstStart = ZonedDateTime.parse(
                "2027-11-07T01:00:00-04:00[America/New_York]");
        ZonedDateTime secondStart = ZonedDateTime.parse(
                "2027-11-07T01:00:00-05:00[America/New_York]");

        AvailabilitySlot first = availabilityService.publish(other.id(), other.id(), firstStart);
        AvailabilitySlot second = availabilityService.publish(other.id(), other.id(), secondStart);

        Assertions.assertNotEquals(first.id(), second.id());
        Assertions.assertEquals(List.of(first, second), availabilityService.findAvailable(other.id()));
    }

    @Test
    void aPreviouslyFutureSlotDisappearsWhenTheClockReachesItsStart() {
        AvailabilitySlot published = availabilityService.publish(
                professional.id(), professional.id(), futureStart);
        Clock laterClock = Clock.fixed(futureStart.toInstant(), ZoneId.of("UTC"));
        AvailabilityService laterService = new AvailabilityService(
                professionalRepository, slotRepository, appointmentRepository, laterClock);

        Assertions.assertTrue(laterService.findAvailable(professional.id()).isEmpty());
        Assertions.assertEquals(published,
                slotRepository.findById(published.id()).orElseThrow());
    }

    @Test
    void queryUsesTheProfessionalsCurrentZoneWithoutChangingStoredSlots() {
        AvailabilitySlot published = availabilityService.publish(
                professional.id(), professional.id(), futureStart);
        ZoneId nextZone = ZoneId.of("Asia/Tokyo");
        professionalRepository.save(new Professional(
                professional.id(), professional.name(), nextZone));

        AvailabilitySlot displayed = availabilityService.findAvailable(professional.id()).get(0);

        Assertions.assertEquals(nextZone, displayed.start().getZone());
        Assertions.assertEquals(published.start().toInstant(), displayed.start().toInstant());
        Assertions.assertEquals(published,
                slotRepository.findById(published.id()).orElseThrow());
    }

    @Test
    void rejectsMissingPublicationAndQueryInputsWithoutStoringSlots() {
        Assertions.assertThrows(NullPointerException.class,
                () -> availabilityService.publish(null, professional.id(), futureStart));
        Assertions.assertThrows(NullPointerException.class,
                () -> availabilityService.publish(professional.id(), null, futureStart));
        Assertions.assertThrows(NullPointerException.class,
                () -> availabilityService.publish(professional.id(), professional.id(), null));
        Assertions.assertThrows(NullPointerException.class,
                () -> availabilityService.findAvailable(null));
        Assertions.assertTrue(slotRepository.findAll().isEmpty());
    }

    @Test
    void separateServicesSharingRepositoriesCannotPublishDuplicateSlots() throws Exception {
        AvailabilityService otherService = new AvailabilityService(
                professionalRepository, slotRepository, appointmentRepository, clock);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(
                    () -> attemptPublication(availabilityService, ready, start));
            Future<Boolean> second = executor.submit(
                    () -> attemptPublication(otherService, ready, start));
            try {
                Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            Assertions.assertNotEquals(first.get(5, TimeUnit.SECONDS),
                    second.get(5, TimeUnit.SECONDS));
        }

        Assertions.assertEquals(1, slotRepository.findAll().size());
        Assertions.assertEquals(slotRepository.findAll(),
                availabilityService.findAvailable(professional.id()));
    }

    private boolean attemptPublication(
            AvailabilityService service, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Publication attempts did not start in time.");
        }
        try {
            service.publish(professional.id(), professional.id(), futureStart);
            return true;
        } catch (IllegalArgumentException exception) {
            Assertions.assertEquals("A published slot already exists at this time.",
                    exception.getMessage());
            return false;
        }
    }

    private void assertPublicationRejected(
            UUID actingId, UUID calendarId, ZonedDateTime start) {
        List<AvailabilitySlot> before = slotRepository.findAll();

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> availabilityService.publish(actingId, calendarId, start));

        Assertions.assertEquals(before, slotRepository.findAll());
    }

    private AvailabilitySlot storeSlot(
            Professional owner, ZonedDateTime start, boolean published) {
        return slotRepository.save(new AvailabilitySlot(
                UUID.randomUUID(), owner.id(), start, published));
    }
}
