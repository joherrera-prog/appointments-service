package com.appointments.repository;

import com.appointments.repository.jdbc.DatabaseSettings;
import com.appointments.repository.jdbc.JdbcAppointmentRepository;
import com.appointments.repository.jdbc.JdbcAvailabilitySlotRepository;
import com.appointments.repository.jdbc.JdbcClientRepository;
import com.appointments.repository.jdbc.JdbcExecutor;
import com.appointments.repository.jdbc.JdbcProfessionalRepository;
import com.appointments.repository.memory.InMemoryAppointmentRepository;
import com.appointments.repository.memory.InMemoryAvailabilitySlotRepository;
import com.appointments.repository.memory.InMemoryClientRepository;
import com.appointments.repository.memory.InMemoryProfessionalRepository;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;

// Group the four repositories that share one storage so the application wires them together.
// close() releases what the storage holds, such as the connections of a pool.
public record Repositories(
        String storage,
        ClientRepository clients,
        ProfessionalRepository professionals,
        AvailabilitySlotRepository slots,
        AppointmentRepository appointments,
        Runnable onClose) implements AutoCloseable {

    public Repositories {
        Objects.requireNonNull(storage, "Storage name must not be null.");
        Objects.requireNonNull(clients, "Client repository must not be null.");
        Objects.requireNonNull(professionals, "Professional repository must not be null.");
        Objects.requireNonNull(slots, "Slot repository must not be null.");
        Objects.requireNonNull(appointments, "Appointment repository must not be null.");
        Objects.requireNonNull(onClose, "Close action must not be null.");
    }

    // Keep records in this process only; they disappear when it ends.
    public static Repositories inMemory() {
        return new Repositories(
                "in-memory",
                new InMemoryClientRepository(),
                new InMemoryProfessionalRepository(),
                new InMemoryAvailabilitySlotRepository(),
                new InMemoryAppointmentRepository(),
                () -> { });
    }

    // Persist records through JDBC; the caller keeps ownership of the DataSource.
    public static Repositories jdbc(DataSource dataSource) {
        return jdbc(dataSource, () -> { });
    }

    // Persist records through JDBC and run onClose when the repositories are closed.
    public static Repositories jdbc(DataSource dataSource, Runnable onClose) {
        JdbcExecutor executor = new JdbcExecutor(dataSource);
        return new Repositories(
                "PostgreSQL",
                new JdbcClientRepository(executor),
                new JdbcProfessionalRepository(executor),
                new JdbcAvailabilitySlotRepository(executor),
                new JdbcAppointmentRepository(executor),
                onClose);
    }

    // Use PostgreSQL when APPOINTMENTS_DB_URL is set, otherwise fall back to memory.
    public static Repositories fromEnvironment(Map<String, String> environment) {
        return DatabaseSettings.fromEnvironment(environment)
                .map(settings -> {
                    HikariDataSource pool = settings.toDataSource();
                    return jdbc(pool, pool::close);
                })
                .orElseGet(Repositories::inMemory);
    }

    @Override
    public void close() {
        onClose.run();
    }
}
