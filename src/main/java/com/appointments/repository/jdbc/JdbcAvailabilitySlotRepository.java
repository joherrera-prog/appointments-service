package com.appointments.repository.jdbc;

import com.appointments.domain.AvailabilitySlot;
import com.appointments.repository.AvailabilitySlotRepository;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// Store slots as instants and rebuild their zone from the owning professional.
public final class JdbcAvailabilitySlotRepository implements AvailabilitySlotRepository {

    private static final String UPSERT = """
            MERGE INTO availability_slots AS target
            USING (VALUES (CAST(? AS UUID), CAST(? AS UUID),
                    CAST(? AS TIMESTAMP WITH TIME ZONE), CAST(? AS BOOLEAN)))
                AS source (id, professional_id, starts_at, published)
            ON target.id = source.id
            WHEN MATCHED THEN
                UPDATE SET professional_id = source.professional_id,
                    starts_at = source.starts_at,
                    published = source.published
            WHEN NOT MATCHED THEN
                INSERT (id, professional_id, starts_at, published)
                VALUES (source.id, source.professional_id, source.starts_at, source.published)
            """;

    private static final String SELECT = """
            SELECT s.id, s.professional_id, s.starts_at, s.published, p.time_zone
            FROM availability_slots s
            JOIN professionals p ON p.id = s.professional_id
            """;

    private static final String ORDER = " ORDER BY s.starts_at, s.id";

    private static final RowMapper<AvailabilitySlot> MAPPER = resultSet -> new AvailabilitySlot(
            resultSet.getObject("id", UUID.class),
            resultSet.getObject("professional_id", UUID.class),
            resultSet.getObject("starts_at", OffsetDateTime.class)
                    .atZoneSameInstant(ZoneId.of(resultSet.getString("time_zone"))),
            resultSet.getBoolean("published"));

    private final JdbcExecutor executor;

    public JdbcAvailabilitySlotRepository(JdbcExecutor executor) {
        this.executor = Objects.requireNonNull(executor, "Executor must not be null.");
    }

    @Override
    public AvailabilitySlot save(AvailabilitySlot slot) {
        Objects.requireNonNull(slot, "Slot must not be null.");
        executor.execute(UPSERT,
                slot.id(),
                slot.professionalId(),
                slot.start().toOffsetDateTime(),
                slot.published());
        return slot;
    }

    @Override
    public Optional<AvailabilitySlot> findById(UUID id) {
        Objects.requireNonNull(id, "Slot ID must not be null.");
        return executor.findOne(SELECT + " WHERE s.id = ?", MAPPER, id);
    }

    @Override
    public List<AvailabilitySlot> findByProfessionalId(UUID professionalId) {
        Objects.requireNonNull(professionalId, "Professional ID must not be null.");
        return executor.findMany(
                SELECT + " WHERE s.professional_id = ?" + ORDER, MAPPER, professionalId);
    }

    @Override
    public List<AvailabilitySlot> findAll() {
        return executor.findMany(SELECT + ORDER, MAPPER);
    }
}
