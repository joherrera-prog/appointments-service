package com.appointments.repository.jdbc;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

// One professional with one published slot, one client and, optionally, a confirmed appointment.
// Every row uses fresh IDs, so the demonstrations can share a real database safely.
final class BookedSlotFixture {

    static final String WITHDRAW_SLOT =
            "UPDATE availability_slots SET published = FALSE WHERE id = ?";
    static final String CANCEL_CONFIRMED_APPOINTMENTS =
            "UPDATE appointments SET status = 'CANCELLED' WHERE slot_id = ? AND status = 'CONFIRMED'";
    static final String COUNT_CONFIRMED_APPOINTMENTS =
            "SELECT COUNT(*) FROM appointments WHERE slot_id = ? AND status = 'CONFIRMED'";
    static final String INSERT_CONFIRMED_APPOINTMENT = """
            INSERT INTO appointments (id, booking_code, client_id, slot_id, status)
            VALUES (?, ?, ?, ?, 'CONFIRMED')
            """;

    // Domain rule: a withdrawn slot must not keep a confirmed appointment.
    private static final String COUNT_RULE_VIOLATIONS = """
            SELECT COUNT(*)
            FROM availability_slots s
            JOIN appointments a ON a.slot_id = s.id
            WHERE s.id = ? AND NOT s.published AND a.status = 'CONFIRMED'
            """;

    final UUID professionalId = UUID.randomUUID();
    final UUID clientId = UUID.randomUUID();
    final UUID slotId = UUID.randomUUID();

    private final JdbcExecutor executor;

    private BookedSlotFixture(JdbcExecutor executor) {
        this.executor = executor;
    }

    static BookedSlotFixture create(JdbcExecutor executor, boolean withConfirmedAppointment) {
        BookedSlotFixture fixture = new BookedSlotFixture(executor);
        executor.execute("INSERT INTO professionals (id, name, time_zone) VALUES (?, ?, ?)",
                fixture.professionalId, "RDBMS Professional", "UTC");
        executor.execute("INSERT INTO clients (id, name, email) VALUES (?, ?, ?)",
                fixture.clientId, "RDBMS Client", "rdbms-client@example.com");
        executor.execute("""
                INSERT INTO availability_slots (id, professional_id, starts_at, published)
                VALUES (?, ?, ?, TRUE)
                """, fixture.slotId, fixture.professionalId,
                OffsetDateTime.of(2030, 1, 15, 9, 0, 0, 0, ZoneOffset.UTC));
        if (withConfirmedAppointment) {
            fixture.insertConfirmedAppointment(executor);
        }
        return fixture;
    }

    void insertConfirmedAppointment(JdbcExecutor target) {
        target.execute(INSERT_CONFIRMED_APPOINTMENT, UUID.randomUUID(),
                "RDBMS-" + UUID.randomUUID().toString().substring(0, 8), clientId, slotId);
    }

    boolean slotPublished() {
        return executor.findOne("SELECT published FROM availability_slots WHERE id = ?",
                resultSet -> resultSet.getBoolean(1), slotId).orElseThrow();
    }

    long confirmedAppointments() {
        return count(executor, COUNT_CONFIRMED_APPOINTMENTS);
    }

    long ruleViolations() {
        return count(executor, COUNT_RULE_VIOLATIONS);
    }

    long count(JdbcExecutor target, String sql) {
        return target.findOne(sql, resultSet -> resultSet.getLong(1), slotId).orElseThrow();
    }

    void delete() {
        executor.execute("DELETE FROM appointments WHERE slot_id = ?", slotId);
        executor.execute("DELETE FROM availability_slots WHERE id = ?", slotId);
        executor.execute("DELETE FROM clients WHERE id = ?", clientId);
        executor.execute("DELETE FROM professionals WHERE id = ?", professionalId);
    }
}
