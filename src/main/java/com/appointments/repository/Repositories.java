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
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;

// Group the four repositories that share one storage so the application wires them together.
public record Repositories(
        String storage,
        ClientRepository clients,
        ProfessionalRepository professionals,
        AvailabilitySlotRepository slots,
        AppointmentRepository appointments) {

    public Repositories {
        Objects.requireNonNull(storage, "Storage name must not be null.");
        Objects.requireNonNull(clients, "Client repository must not be null.");
        Objects.requireNonNull(professionals, "Professional repository must not be null.");
        Objects.requireNonNull(slots, "Slot repository must not be null.");
        Objects.requireNonNull(appointments, "Appointment repository must not be null.");
    }

    // Keep records in this process only; they disappear when it ends.
    public static Repositories inMemory() {
        return new Repositories(
                "in-memory",
                new InMemoryClientRepository(),
                new InMemoryProfessionalRepository(),
                new InMemoryAvailabilitySlotRepository(),
                new InMemoryAppointmentRepository());
    }

    // Persist records through JDBC using connections from the given DataSource.
    public static Repositories jdbc(DataSource dataSource) {
        JdbcExecutor executor = new JdbcExecutor(dataSource);
        return new Repositories(
                "PostgreSQL",
                new JdbcClientRepository(executor),
                new JdbcProfessionalRepository(executor),
                new JdbcAvailabilitySlotRepository(executor),
                new JdbcAppointmentRepository(executor));
    }

    // Use PostgreSQL when APPOINTMENTS_DB_URL is set, otherwise fall back to memory.
    public static Repositories fromEnvironment(Map<String, String> environment) {
        return DatabaseSettings.fromEnvironment(environment)
                .map(settings -> jdbc(settings.toDataSource()))
                .orElseGet(Repositories::inMemory);
    }
}
