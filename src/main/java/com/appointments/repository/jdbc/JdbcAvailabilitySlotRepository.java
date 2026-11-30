package com.appointments.repository.jdbc;

import com.appointments.domain.AvailabilitySlot;
import com.appointments.repository.AvailabilitySlotRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Implement the availability slot storage contract using SQLite.
@Repository
public class JdbcAvailabilitySlotRepository implements AvailabilitySlotRepository {

    private final JdbcClient jdbcClient;

    // Spring supplies the required JDBC client through constructor injection.
    public JdbcAvailabilitySlotRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public AvailabilitySlot save(AvailabilitySlot slot) {
        Objects.requireNonNull(slot, "Slot must not be null.");

        // Insert a new slot or replace the stored values for the same slot ID.
        // The table also rejects duplicate professional/instant combinations.
        String sql = """
                INSERT INTO availability_slots
                    (id, professional_id, start_utc, time_zone, published)
                VALUES (:id, :professionalId, :startUtc, :timeZone, :published)
                ON CONFLICT(id) DO UPDATE SET
                    professional_id = excluded.professional_id,
                    start_utc = excluded.start_utc,
                    time_zone = excluded.time_zone,
                    published = excluded.published
                """;

        jdbcClient.sql(sql)
                .param("id", slot.id().toString())
                .param("professionalId", slot.professionalId().toString())
                // Normalize the instant so equivalent times have the same text.
                .param("startUtc", slot.start().toInstant().toString())
                .param("timeZone", slot.start().getZone().getId())
                .param("published", slot.published() ? 1 : 0)
                .update();

        return slot;
    }

    @Override
    public Optional<AvailabilitySlot> findById(UUID id) {
        Objects.requireNonNull(id, "Slot ID must not be null.");

        String sql = """
                SELECT id, professional_id, start_utc, time_zone, published
                FROM availability_slots
                WHERE id = :id
                """;

        return jdbcClient.sql(sql)
                .param("id", id.toString())
                .query((resultSet, rowNumber) -> readSlot(resultSet))
                .optional();
    }

    @Override
    public List<AvailabilitySlot> findByProfessionalId(UUID professionalId) {
        Objects.requireNonNull(
                professionalId, "Professional ID must not be null.");

        String sql = """
                SELECT id, professional_id, start_utc, time_zone, published
                FROM availability_slots
                WHERE professional_id = :professionalId
                """;

        // Return all of this professional's slots, including withdrawn slots.
        // The service decides which slots are publicly available.
        return List.copyOf(jdbcClient.sql(sql)
                .param("professionalId", professionalId.toString())
                .query((resultSet, rowNumber) -> readSlot(resultSet))
                .list());
    }

    @Override
    public List<AvailabilitySlot> findAll() {
        String sql = """
                SELECT id, professional_id, start_utc, time_zone, published
                FROM availability_slots
                """;

        // Keep the unmodifiable snapshot behavior of the in-memory repository.
        return List.copyOf(jdbcClient.sql(sql)
                .query((resultSet, rowNumber) -> readSlot(resultSet))
                .list());
    }

    // Convert one SQL result row into an immutable domain record.
    private static AvailabilitySlot readSlot(ResultSet resultSet) throws SQLException {
        Instant instant = Instant.parse(resultSet.getString("start_utc"));
        ZoneId timeZone = ZoneId.of(resultSet.getString("time_zone"));
        ZonedDateTime start = instant.atZone(timeZone);

        return new AvailabilitySlot(
                UUID.fromString(resultSet.getString("id")),
                UUID.fromString(resultSet.getString("professional_id")),
                start,
                resultSet.getInt("published") == 1);
    }
}
