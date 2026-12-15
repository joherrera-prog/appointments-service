package com.appointments.repository;

import com.appointments.domain.Client;
import java.util.Optional;
import java.util.UUID;

// Define the operations needed to store and retrieve clients.
public interface ClientRepository {

    Client save(Client client);

    Optional<Client> findById(UUID id);
}