package com.appointments.repository.jdbc;

import com.appointments.domain.Professional;
import com.appointments.repository.ProfessionalRepository;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// Store professionals in a relational database through JdbcExecutor.
public final class JdbcProfessionalRepository implements ProfessionalRepository {

    private static final String UPSERT = """
            MERGE INTO professionals AS target
            USING (VALUES (CAST(? AS UUID), CAST(? AS VARCHAR), CAST(? AS VARCHAR)))
                AS source (id, name, time_zone)
            ON target.id = source.id
            WHEN MATCHED THEN
                UPDATE SET name = source.name, time_zone = source.time_zone
            WHEN NOT MATCHED THEN
                INSERT (id, name, time_zone)
                VALUES (source.id, source.name, source.time_zone)
            """;

    private static final String FIND_BY_ID =
            "SELECT id, name, time_zone FROM professionals WHERE id = ?";

    private static final RowMapper<Professional> MAPPER = resultSet -> new Professional(
            resultSet.getObject("id", UUID.class),
            resultSet.getString("name"),
            ZoneId.of(resultSet.getString("time_zone")));

    private final JdbcExecutor executor;

    public JdbcProfessionalRepository(JdbcExecutor executor) {
        this.executor = Objects.requireNonNull(executor, "Executor must not be null.");
    }

    @Override
    public Professional save(Professional professional) {
        Objects.requireNonNull(professional, "Professional must not be null.");
        executor.execute(UPSERT,
                professional.id(),
                professional.name(),
                professional.timeZone().getId());
        return professional;
    }

    @Override
    public Optional<Professional> findById(UUID id) {
        Objects.requireNonNull(id, "Professional ID must not be null.");
        return executor.findOne(FIND_BY_ID, MAPPER, id);
    }
}
