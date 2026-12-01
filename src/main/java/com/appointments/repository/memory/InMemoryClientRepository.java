package com.appointments.repository.memory;

import com.appointments.domain.Client;
import com.appointments.repository.ClientRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// Store clients in memory using their IDs as lookup keys.
public final class InMemoryClientRepository
        implements ClientRepository {

    private final Map<UUID, Client> clientsById = new HashMap<>();

    @Override
    public synchronized Client save(Client client) {
        Objects.requireNonNull(client, "Client must not be null.");

        // Insert the client or replace the record with the same ID.
        clientsById.put(client.id(), client);

        return client;
    }

    @Override
    public synchronized Optional<Client> findById(UUID id) {
        Objects.requireNonNull(id, "Client ID must not be null.");

        // Return an empty Optional when the ID is not registered.
        return Optional.ofNullable(clientsById.get(id));
    }
}