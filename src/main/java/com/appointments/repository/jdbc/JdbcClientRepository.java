package com.appointments.repository.jdbc;

import com.appointments.domain.Client;
import com.appointments.repository.ClientRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// Store clients in a relational database through JdbcExecutor.
public final class JdbcClientRepository implements ClientRepository {

    private static final String UPSERT = """
            MERGE INTO clients AS target
            USING (VALUES (CAST(? AS UUID), CAST(? AS VARCHAR), CAST(? AS VARCHAR)))
                AS source (id, name, email)
            ON target.id = source.id
            WHEN MATCHED THEN
                UPDATE SET name = source.name, email = source.email
            WHEN NOT MATCHED THEN
                INSERT (id, name, email) VALUES (source.id, source.name, source.email)
            """;

    private static final String FIND_BY_ID =
            "SELECT id, name, email FROM clients WHERE id = ?";

    private static final RowMapper<Client> MAPPER = resultSet -> new Client(
            resultSet.getObject("id", UUID.class),
            resultSet.getString("name"),
            resultSet.getString("email"));

    private final JdbcExecutor executor;

    public JdbcClientRepository(JdbcExecutor executor) {
        this.executor = Objects.requireNonNull(executor, "Executor must not be null.");
    }

    @Override
    public Client save(Client client) {
        Objects.requireNonNull(client, "Client must not be null.");
        executor.execute(UPSERT, client.id(), client.name(), client.email());
        return client;
    }

    @Override
    public Optional<Client> findById(UUID id) {
        Objects.requireNonNull(id, "Client ID must not be null.");
        return executor.findOne(FIND_BY_ID, MAPPER, id);
    }
}
