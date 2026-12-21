package com.appointments.repository.jdbc;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.domain.AvailabilitySlot;
import com.appointments.domain.Client;
import com.appointments.domain.Professional;
import com.appointments.repository.Repositories;
import com.zaxxer.hikari.HikariDataSource;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

// Run the JDBC repositories against the real PostgreSQL in Docker.
// Skipped unless APPOINTMENTS_DB_URL, _USER and _PASSWORD are set; every row it creates is deleted.
class PostgresRepositoriesTest {

    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");

    private JdbcExecutor executor;
    private Repositories repositories;
    private Professional professional;
    private Client client;

    @BeforeEach
    void connect() {
        Optional<DatabaseSettings> settings = DatabaseSettings.fromEnvironment(System.getenv());
        Assumptions.assumeTrue(settings.isPresent(),
                "Set " + DatabaseSettings.URL_VARIABLE + " to run against PostgreSQL");
        HikariDataSource pool = settings.orElseThrow().toDataSource();
        executor = new JdbcExecutor(pool);
        repositories = Repositories.jdbc(pool, pool::close);
        professional = repositories.professionals().save(
                new Professional(UUID.randomUUID(), "IT Professional", TOKYO));
        client = repositories.clients().save(
                new Client(UUID.randomUUID(), "IT Client", "it-client@example.com"));
    }

    @AfterEach
    void deleteCreatedRows() {
        if (executor == null) {
            return;
        }
        executor.execute("DELETE FROM appointments WHERE client_id = ?", client.id());
        executor.execute("DELETE FROM availability_slots WHERE professional_id = ?", professional.id());
        executor.execute("DELETE FROM clients WHERE id = ?", client.id());
        executor.execute("DELETE FROM professionals WHERE id = ?", professional.id());
        repositories.close();
    }

    private AvailabilitySlot saveSlot(int hour) {
        ZonedDateTime start = ZonedDateTime.of(2030, 1, 15, hour, 0, 0, 0, TOKYO);
        return repositories.slots().save(
                new AvailabilitySlot(UUID.randomUUID(), professional.id(), start, true));
    }

    private Appointment confirmed(AvailabilitySlot slot) {
        String code = "IT-" + UUID.randomUUID().toString().substring(0, 8);
        return new Appointment(
                UUID.randomUUID(), code, client.id(), slot.id(), AppointmentStatus.CONFIRMED);
    }

    @Test
    void upsertsRoundTripThroughPostgres() {
        Professional renamed = new Professional(professional.id(), "IT Renamed", TOKYO);
        repositories.professionals().save(renamed);
        AvailabilitySlot slot = saveSlot(9);

        Assertions.assertEquals(Optional.of(renamed),
                repositories.professionals().findById(professional.id()));
        Assertions.assertEquals(Optional.of(client), repositories.clients().findById(client.id()));
        Assertions.assertEquals(List.of(slot),
                repositories.slots().findByProfessionalId(professional.id()));
    }

    @Test
    void appointmentLifecyclePersists() {
        AvailabilitySlot nine = saveSlot(9);
        AvailabilitySlot ten = saveSlot(10);
        Appointment appointment = repositories.appointments().save(confirmed(nine));

        repositories.appointments().save(appointment.reschedule(ten.id()));
        Assertions.assertEquals(ten.id(), repositories.appointments()
                .findByBookingCode(appointment.bookingCode()).orElseThrow().slotId());

        repositories.appointments().save(appointment.cancel());
        Assertions.assertTrue(repositories.appointments().deleteById(appointment.id()));
        Assertions.assertTrue(repositories.appointments().findById(appointment.id()).isEmpty());
    }

    @Test
    void partialIndexAllowsOneConfirmedAppointmentPerSlot() {
        AvailabilitySlot slot = saveSlot(11);
        Appointment first = repositories.appointments().save(confirmed(slot));

        Assertions.assertThrows(DataAccessException.class,
                () -> repositories.appointments().save(confirmed(slot)));

        repositories.appointments().save(first.cancel());
        Assertions.assertDoesNotThrow(() -> repositories.appointments().save(confirmed(slot)));
    }
}
