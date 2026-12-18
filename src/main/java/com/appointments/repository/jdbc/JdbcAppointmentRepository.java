package com.appointments.repository.jdbc;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.repository.AppointmentRepository;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// Store appointments; the database enforces booking-code uniqueness.
public final class JdbcAppointmentRepository implements AppointmentRepository {

    private static final String UPSERT = """
            MERGE INTO appointments AS target
            USING (VALUES (CAST(? AS UUID), CAST(? AS VARCHAR), CAST(? AS UUID),
                    CAST(? AS UUID), CAST(? AS VARCHAR)))
                AS source (id, booking_code, client_id, slot_id, status)
            ON target.id = source.id
            WHEN MATCHED THEN
                UPDATE SET booking_code = source.booking_code,
                    client_id = source.client_id,
                    slot_id = source.slot_id,
                    status = source.status
            WHEN NOT MATCHED THEN
                INSERT (id, booking_code, client_id, slot_id, status)
                VALUES (source.id, source.booking_code, source.client_id,
                    source.slot_id, source.status)
            """;

    private static final String SELECT =
            "SELECT id, booking_code, client_id, slot_id, status FROM appointments";

    private static final RowMapper<Appointment> MAPPER = resultSet -> new Appointment(
            resultSet.getObject("id", UUID.class),
            resultSet.getString("booking_code"),
            resultSet.getObject("client_id", UUID.class),
            resultSet.getObject("slot_id", UUID.class),
            AppointmentStatus.valueOf(resultSet.getString("status")));

    private final JdbcExecutor executor;

    public JdbcAppointmentRepository(JdbcExecutor executor) {
        this.executor = Objects.requireNonNull(executor, "Executor must not be null.");
    }

    @Override
    public Appointment save(Appointment appointment) {
        Objects.requireNonNull(appointment, "Appointment must not be null.");
        executor.execute(UPSERT,
                appointment.id(),
                appointment.bookingCode(),
                appointment.clientId(),
                appointment.slotId(),
                appointment.status().name());
        return appointment;
    }

    @Override
    public Optional<Appointment> findById(UUID id) {
        Objects.requireNonNull(id, "Appointment ID must not be null.");
        return executor.findOne(SELECT + " WHERE id = ?", MAPPER, id);
    }

    @Override
    public Optional<Appointment> findByBookingCode(String bookingCode) {
        Objects.requireNonNull(bookingCode, "Booking code must not be null.");
        return executor.findOne(SELECT + " WHERE booking_code = ?", MAPPER, bookingCode);
    }

    @Override
    public List<Appointment> findAll() {
        return executor.findMany(SELECT + " ORDER BY booking_code", MAPPER);
    }

    @Override
    public boolean deleteById(UUID id) {
        Objects.requireNonNull(id, "Appointment ID must not be null.");
        return executor.execute("DELETE FROM appointments WHERE id = ?", id) > 0;
    }
}
