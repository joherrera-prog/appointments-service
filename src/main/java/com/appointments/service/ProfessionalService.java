package com.appointments.service;

import com.appointments.domain.Professional;
import com.appointments.repository.ProfessionalRepository;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// Register and retrieve professionals independently of the terminal interface.
public final class ProfessionalService {

    private final ProfessionalRepository professionalRepository;

    public ProfessionalService(ProfessionalRepository professionalRepository) {
        this.professionalRepository = Objects.requireNonNull(
                professionalRepository, "Professional repository must not be null.");
    }

    public Professional register(String name, ZoneId timeZone) {
        Professional professional = new Professional(UUID.randomUUID(), name, timeZone);
        return professionalRepository.save(professional);
    }

    public Optional<Professional> findById(UUID id) {
        return professionalRepository.findById(id);
    }
}