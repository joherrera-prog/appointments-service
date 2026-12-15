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
import com.appointments.service.dto.AppointmentSummary;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClientAppointmentQueryTest {

    private InMemoryClientRepository clients;
    private InMemoryProfessionalRepository professionals;
    private InMemoryAvailabilitySlotRepository slots;
    private InMemoryAppointmentRepository appointments;
    private AppointmentService service;
    private Client client;
    private Professional professional;
    private ZonedDateTime start;

    @BeforeEach
    void setUp() {
        clients = new InMemoryClientRepository();
        professionals = new InMemoryProfessionalRepository();
        slots = new InMemoryAvailabilitySlotRepository();
        appointments = new InMemoryAppointmentRepository();
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T18:00:00Z"), ZoneId.of("UTC"));
        service = new AppointmentService(clients, professionals, slots, appointments, clock);
        client = clients.save(new Client(UUID.randomUUID(), "Joe", "joe@example.com"));
        professional = professionals.save(new Professional(UUID.randomUUID(),
                "Tattoo artist", ZoneId.of("America/Mexico_City")));
        start = ZonedDateTime.parse("2026-12-02T16:00:00Z");
    }

    @Test
    void registeredClientWithNoAppointmentsReceivesAnEmptyList() {
        Assertions.assertTrue(service.findByClientId(client.id()).isEmpty());
    }

    @Test
    void unknownClientIsRejectedWithoutChangingExistingAppointments() {
        Appointment existing = storeAppointment(
                client, professional, start, AppointmentStatus.CONFIRMED);
        UUID unknown = UUID.randomUUID();

        IllegalArgumentException exception = Assertions.assertThrows(
                IllegalArgumentException.class, () -> service.findByClientId(unknown));

        Assertions.assertEquals("Client does not exist.", exception.getMessage());
        Assertions.assertEquals(List.of(existing), appointments.findAll());
    }

    @Test
    void missingClientIdIsRejected() {
        Assertions.assertThrows(NullPointerException.class, () -> service.findByClientId(null));
        Assertions.assertTrue(appointments.findAll().isEmpty());
    }

    @Test
    void listsOnlyThisClientsConfirmedAndCancelledAppointmentsIncludingHistory() {
        // Historical/cancelled fixtures are stored directly to isolate the query.
        Appointment later = storeAppointment(client, professional,
                start, AppointmentStatus.CONFIRMED);
        Appointment earlier = storeAppointment(client, professional,
                start.minusDays(3), AppointmentStatus.CANCELLED);
        slots.save(slots.findById(earlier.slotId()).orElseThrow().withdraw());
        Client other = clients.save(new Client(UUID.randomUUID(), "Ana", "ana@example.com"));
        storeAppointment(other, professional, start.plusHours(1), AppointmentStatus.CONFIRMED);
        // Unrelated inconsistent data must not be read while querying this client.
        appointments.save(new Appointment(UUID.randomUUID(), "OTHER", other.id(),
                UUID.randomUUID(), AppointmentStatus.CONFIRMED));

        List<AppointmentSummary> found = service.findByClientId(client.id());

        Assertions.assertEquals(List.of(expected(earlier, professional),
                expected(later, professional)), found);
        Assertions.assertEquals(4, appointments.findAll().size());
        Assertions.assertEquals(earlier, appointments.findById(earlier.id()).orElseThrow());
    }

    @Test
    void resultsIncludeEachProfessionalsDetailsAndOwnTimeZone() {
        Professional other = professionals.save(new Professional(UUID.randomUUID(),
                "Nepal artist", ZoneId.of("Asia/Kathmandu")));
        Appointment first = storeAppointment(client, professional,
                start, AppointmentStatus.CONFIRMED);
        Appointment second = storeAppointment(client, other,
                start.plusHours(1), AppointmentStatus.CANCELLED);

        List<AppointmentSummary> found = service.findByClientId(client.id());

        Assertions.assertEquals(List.of(expected(first, professional), expected(second, other)), found);
        Assertions.assertEquals(professional.timeZone(), found.get(0).start().getZone());
        Assertions.assertEquals(other.timeZone(), found.get(1).start().getZone());
        Assertions.assertEquals(other.timeZone(), found.get(1).end().getZone());
        Assertions.assertEquals(start.plusHours(1).toInstant(), found.get(1).start().toInstant());
        Assertions.assertEquals(start.plusHours(2).toInstant(), found.get(1).end().toInstant());
    }

    @Test
    void usesCurrentProfessionalConfigurationWithoutChangingTheStoredSlot() {
        Appointment appointment = storeAppointment(client, professional,
                start, AppointmentStatus.CONFIRMED);
        AvailabilitySlot originalSlot = slots.findById(appointment.slotId()).orElseThrow();
        Professional changed = professionals.save(new Professional(professional.id(),
                "Updated artist", ZoneId.of("Asia/Kathmandu")));

        AppointmentSummary found = service.findByClientId(client.id()).get(0);

        Assertions.assertEquals(expected(appointment, changed), found);
        Assertions.assertEquals(originalSlot, slots.findById(originalSlot.id()).orElseThrow());
        Assertions.assertEquals(appointment, appointments.findById(appointment.id()).orElseThrow());
    }

    @Test
    void returnedListIsAnImmutableSnapshotAndNewQueriesReflectStatusChanges() {
        Appointment appointment = storeAppointment(client, professional,
                start, AppointmentStatus.CONFIRMED);
        List<AppointmentSummary> snapshot = service.findByClientId(client.id());

        Assertions.assertThrows(UnsupportedOperationException.class, snapshot::clear);
        appointments.save(appointment.cancel());
        List<AppointmentSummary> updated = service.findByClientId(client.id());

        Assertions.assertEquals(AppointmentStatus.CONFIRMED, snapshot.get(0).status());
        Assertions.assertEquals(AppointmentStatus.CANCELLED, updated.get(0).status());
        Assertions.assertEquals(snapshot.get(0).bookingCode(), updated.get(0).bookingCode());
    }

    @Test
    void missingSlotProducesAnExplicitDataConsistencyError() {
        Appointment broken = appointments.save(new Appointment(UUID.randomUUID(),
                "BROKEN", client.id(), UUID.randomUUID(), AppointmentStatus.CONFIRMED));

        IllegalStateException exception = Assertions.assertThrows(
                IllegalStateException.class, () -> service.findByClientId(client.id()));

        Assertions.assertEquals("Appointment slot does not exist.", exception.getMessage());
        Assertions.assertEquals(List.of(broken), appointments.findAll());
    }

    @Test
    void missingProfessionalProducesAnExplicitDataConsistencyError() {
        Professional unregistered = new Professional(
                UUID.randomUUID(), "Missing", ZoneId.of("UTC"));
        Appointment broken = storeAppointment(client, unregistered,
                start, AppointmentStatus.CONFIRMED);

        IllegalStateException exception = Assertions.assertThrows(
                IllegalStateException.class, () -> service.findByClientId(client.id()));

        Assertions.assertEquals("Appointment professional does not exist.", exception.getMessage());
        Assertions.assertEquals(List.of(broken), appointments.findAll());
    }

    private Appointment storeAppointment(
            Client owner, Professional provider, ZonedDateTime beginning, AppointmentStatus status) {
        AvailabilitySlot slot = slots.save(new AvailabilitySlot(
                UUID.randomUUID(), provider.id(), beginning, true));
        UUID id = UUID.randomUUID();
        return appointments.save(new Appointment(id, "APT-" + id, owner.id(), slot.id(), status));
    }

    private AppointmentSummary expected(Appointment appointment, Professional provider) {
        AvailabilitySlot slot = slots.findById(appointment.slotId()).orElseThrow();
        return new AppointmentSummary(appointment.id(), appointment.bookingCode(), provider.id(),
                provider.name(), slot.start().withZoneSameInstant(provider.timeZone()),
                slot.end().withZoneSameInstant(provider.timeZone()), appointment.status());
    }
}
