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
import com.appointments.service.dto.ProfessionalCalendarEntry;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ProfessionalCalendarServiceTest {

    private InMemoryClientRepository clients;
    private InMemoryProfessionalRepository professionals;
    private InMemoryAvailabilitySlotRepository slots;
    private InMemoryAppointmentRepository appointments;
    private ProfessionalCalendarService service;
    private Professional professional;
    private Client client;
    private ZonedDateTime start;

    @BeforeEach
    void setUp() {
        clients = new InMemoryClientRepository();
        professionals = new InMemoryProfessionalRepository();
        slots = new InMemoryAvailabilitySlotRepository();
        appointments = new InMemoryAppointmentRepository();
        service = new ProfessionalCalendarService(clients, professionals, slots, appointments);
        professional = professionals.save(new Professional(UUID.randomUUID(),
                "Tattoo artist", ZoneId.of("America/Mexico_City")));
        client = clients.save(new Client(UUID.randomUUID(), "Joe Herrera", "joe@example.com"));
        start = ZonedDateTime.parse("2026-12-02T16:00:00Z");
    }

    @Test
    void registeredProfessionalWithNoAppointmentsReceivesAnEmptyCalendar() {
        Assertions.assertTrue(service.findAppointments(professional.id(), null, null).isEmpty());
    }

    @Test
    void unknownProfessionalIsRejectedWithoutChangingStoredAppointments() {
        Appointment existing = store(professional, client, start, AppointmentStatus.CONFIRMED);
        UUID unknown = UUID.randomUUID();

        IllegalArgumentException exception = Assertions.assertThrows(
                IllegalArgumentException.class, () -> service.findAppointments(unknown, null, null));

        Assertions.assertEquals("Professional does not exist.", exception.getMessage());
        Assertions.assertEquals(List.of(existing), appointments.findAll());
    }

    @Test
    void missingProfessionalIdIsRejected() {
        Assertions.assertThrows(NullPointerException.class,
                () -> service.findAppointments(null, null, null));
    }

    @Test
    void calendarListsOnlyOwnedAppointmentsWithClientDetailsAndAllStatusesAndDates() {
        // Store history directly to test calendar queries independently of booking time rules.
        Appointment future = store(professional, client, start, AppointmentStatus.CONFIRMED);
        Appointment historical = store(professional, client,
                start.minusDays(5), AppointmentStatus.CANCELLED);
        slots.save(slots.findById(historical.slotId()).orElseThrow().withdraw());
        Professional other = professionals.save(new Professional(
                UUID.randomUUID(), "Other", professional.timeZone()));
        Client unrelated = new Client(UUID.randomUUID(), "Unregistered", "other@example.com");
        store(other, unrelated, start.plusHours(1), AppointmentStatus.CONFIRMED);
        slots.save(new AvailabilitySlot(UUID.randomUUID(), professional.id(), start.plusHours(2), true));

        List<ProfessionalCalendarEntry> found = service.findAppointments(professional.id(), null, null);

        Assertions.assertEquals(List.of(expected(historical), expected(future)), found);
        Assertions.assertEquals(client.id(), found.get(0).clientId());
        Assertions.assertEquals("Joe Herrera", found.get(0).clientName());
        Assertions.assertEquals(professional.timeZone(), found.get(0).start().getZone());
        Assertions.assertEquals(professional.timeZone(), found.get(0).end().getZone());
        Assertions.assertEquals(3, appointments.findAll().size());
    }

    @Test
    void dateFilterUsesTheLocalStartDayAtBothMidnightBoundaries() {
        store(professional, client, ZonedDateTime.parse("2026-12-02T05:00:00Z"),
                AppointmentStatus.CONFIRMED);
        Appointment midnight = store(professional, client,
                ZonedDateTime.parse("2026-12-02T06:00:00Z"), AppointmentStatus.CONFIRMED);
        Appointment lastHour = store(professional, client,
                ZonedDateTime.parse("2026-12-03T05:00:00Z"), AppointmentStatus.CANCELLED);
        store(professional, client, ZonedDateTime.parse("2026-12-03T06:00:00Z"),
                AppointmentStatus.CONFIRMED);

        List<ProfessionalCalendarEntry> found = service.findAppointments(
                professional.id(), LocalDate.parse("2026-12-02"), null);

        Assertions.assertEquals(List.of(expected(midnight), expected(lastHour)), found);
        Assertions.assertEquals(LocalDate.parse("2026-12-02"), found.get(0).start().toLocalDate());
        Assertions.assertEquals(LocalDate.parse("2026-12-03"), found.get(1).end().toLocalDate());
    }

    @ParameterizedTest
    @EnumSource(AppointmentStatus.class)
    void statusFilterReturnsOnlyTheRequestedStatus(AppointmentStatus status) {
        Appointment confirmed = store(professional, client, start, AppointmentStatus.CONFIRMED);
        Appointment cancelled = store(professional, client,
                start.plusHours(1), AppointmentStatus.CANCELLED);

        List<ProfessionalCalendarEntry> found = service.findAppointments(professional.id(), null, status);

        Appointment selected = status == AppointmentStatus.CONFIRMED ? confirmed : cancelled;
        Assertions.assertEquals(List.of(expected(selected)), found);
    }

    @Test
    void dateAndStatusFiltersAreAppliedTogether() {
        Appointment selected = store(professional, client, start, AppointmentStatus.CANCELLED);
        store(professional, client, start.plusHours(1), AppointmentStatus.CONFIRMED);
        store(professional, client, start.plusDays(1), AppointmentStatus.CANCELLED);

        List<ProfessionalCalendarEntry> found = service.findAppointments(professional.id(),
                LocalDate.parse("2026-12-02"), AppointmentStatus.CANCELLED);

        Assertions.assertEquals(List.of(expected(selected)), found);
    }

    @Test
    void unmatchedDateReturnsAnEmptyList() {
        store(professional, client, start, AppointmentStatus.CONFIRMED);
        Assertions.assertTrue(service.findAppointments(professional.id(),
                LocalDate.parse("2026-12-10"), null).isEmpty());
    }

    @Test
    void unmatchedStatusReturnsAnEmptyList() {
        store(professional, client, start, AppointmentStatus.CANCELLED);
        Assertions.assertTrue(service.findAppointments(
                professional.id(), null, AppointmentStatus.CONFIRMED).isEmpty());
    }

    @Test
    void updatedProfessionalZoneChangesTheLocalDateFilterWithoutChangingStoredInstants() {
        ZonedDateTime beginning = ZonedDateTime.parse("2026-12-02T05:00:00Z");
        Appointment appointment = store(professional, client, beginning, AppointmentStatus.CONFIRMED);
        AvailabilitySlot originalSlot = slots.findById(appointment.slotId()).orElseThrow();
        Assertions.assertEquals(1, service.findAppointments(professional.id(),
                LocalDate.parse("2026-12-01"), null).size());
        professional = professionals.save(new Professional(
                professional.id(), professional.name(), ZoneId.of("Asia/Tokyo")));

        List<ProfessionalCalendarEntry> found = service.findAppointments(professional.id(),
                LocalDate.parse("2026-12-02"), null);

        Assertions.assertEquals(List.of(expected(appointment)), found);
        Assertions.assertEquals(beginning.toInstant(), found.get(0).start().toInstant());
        Assertions.assertEquals(professional.timeZone(), found.get(0).start().getZone());
        Assertions.assertTrue(service.findAppointments(professional.id(),
                LocalDate.parse("2026-12-01"), null).isEmpty());
        Assertions.assertEquals(originalSlot, slots.findById(originalSlot.id()).orElseThrow());
    }

    @Test
    void repeatedDaylightSavingHourIsIncludedTwiceAndOrderedByInstant() {
        professional = professionals.save(new Professional(
                professional.id(), professional.name(), ZoneId.of("America/New_York")));
        Appointment second = store(professional, client,
                ZonedDateTime.parse("2027-11-07T06:00:00Z"), AppointmentStatus.CONFIRMED);
        Appointment first = store(professional, client,
                ZonedDateTime.parse("2027-11-07T05:00:00Z"), AppointmentStatus.CONFIRMED);

        List<ProfessionalCalendarEntry> found = service.findAppointments(professional.id(),
                LocalDate.parse("2027-11-07"), null);

        Assertions.assertEquals(List.of(expected(first), expected(second)), found);
        Assertions.assertEquals(found.get(0).start().toLocalDateTime(),
                found.get(1).start().toLocalDateTime());
        Assertions.assertNotEquals(found.get(0).start().getOffset(), found.get(1).start().getOffset());
    }

    @Test
    void resultsAreImmutableSnapshotsAndLaterQueriesReflectStatusChanges() {
        Appointment appointment = store(professional, client, start, AppointmentStatus.CONFIRMED);
        List<ProfessionalCalendarEntry> snapshot = service.findAppointments(professional.id(), null, null);

        Assertions.assertThrows(UnsupportedOperationException.class, snapshot::clear);
        appointments.save(appointment.cancel());

        Assertions.assertEquals(AppointmentStatus.CONFIRMED, snapshot.get(0).status());
        Assertions.assertEquals(AppointmentStatus.CANCELLED,
                service.findAppointments(professional.id(), null, null).get(0).status());
    }

    @Test
    void matchingAppointmentWithoutAClientProducesAnExplicitConsistencyError() {
        Client missing = new Client(UUID.randomUUID(), "Missing", "missing@example.com");
        Appointment broken = store(professional, missing, start, AppointmentStatus.CONFIRMED);

        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
                () -> service.findAppointments(professional.id(), null, null));

        Assertions.assertEquals("Appointment client does not exist.", exception.getMessage());
        Assertions.assertEquals(List.of(broken), appointments.findAll());
    }

    @Test
    void calendarUsesCurrentClientDetailsWithoutChangingAppointmentIdentity() {
        Appointment appointment = store(professional, client, start, AppointmentStatus.CONFIRMED);
        client = clients.save(new Client(client.id(), "Updated name", client.email()));

        ProfessionalCalendarEntry found = service.findAppointments(professional.id(), null, null).get(0);

        Assertions.assertEquals("Updated name", found.clientName());
        Assertions.assertEquals(client.id(), found.clientId());
        Assertions.assertEquals(appointment.id(), found.id());
        Assertions.assertEquals(appointment, appointments.findById(appointment.id()).orElseThrow());
    }

    private Appointment store(Professional provider, Client owner,
            ZonedDateTime beginning, AppointmentStatus status) {
        AvailabilitySlot slot = slots.save(new AvailabilitySlot(
                UUID.randomUUID(), provider.id(), beginning, true));
        UUID id = UUID.randomUUID();
        return appointments.save(new Appointment(id, "APT-" + id, owner.id(), slot.id(), status));
    }

    private ProfessionalCalendarEntry expected(Appointment appointment) {
        AvailabilitySlot slot = slots.findById(appointment.slotId()).orElseThrow();
        Client owner = clients.findById(appointment.clientId()).orElseThrow();
        return new ProfessionalCalendarEntry(appointment.id(), appointment.bookingCode(),
                owner.id(), owner.name(), slot.start().withZoneSameInstant(professional.timeZone()),
                slot.end().withZoneSameInstant(professional.timeZone()), appointment.status());
    }
}
