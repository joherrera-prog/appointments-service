package com.appointments.service;

import com.appointments.domain.Client;
import com.appointments.repository.ClientRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// Register and retrieve clients independently of the terminal interface.
public final class ClientService {

    private final ClientRepository clientRepository;

    public ClientService(ClientRepository clientRepository) {
        this.clientRepository = Objects.requireNonNull(
                clientRepository, "Client repository must not be null.");
    }

    public Client register(String name, String email) {
        // The record constructor validates the required information.
        Client client = new Client(UUID.randomUUID(), name, email);
        return clientRepository.save(client
        );
    }

    public Optional<Client> findById(UUID id) {
        return clientRepository.findById(id);
    }
}