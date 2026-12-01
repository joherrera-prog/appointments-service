package com.appointments.service;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.domain.AvailabilitySlot;
import com.appointments.repository.AppointmentRepository;
import com.appointments.repository.AvailabilitySlotRepository;
import com.appointments.repository.ClientRepository;
import com.appointments.repository.ProfessionalRepository;
import com.appointments.domain.Professional;
import com.appointments.service.dto.AppointmentSummary;
import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

// Coordinate appointment bookings and client queries.
public final class AppointmentService {

    private final ClientRepository clientRepository;
    private final ProfessionalRepository professionalRepository;
    private final AvailabilitySlotRepository slotRepository;
    private final AppointmentRepository appointmentRepository;
    private final Clock clock;

    public AppointmentService(
            ClientRepository clientRepository,
            ProfessionalRepository professionalRepository,
            AvailabilitySlotRepository slotRepository,
            AppointmentRepository appointmentRepository,
            Clock clock) {

        this.clientRepository = Objects.requireNonNull(
                clientRepository, "Client repository must not be null.");
        this.professionalRepository = Objects.requireNonNull(
                professionalRepository, "Professional repository must not be null.");
        this.slotRepository = Objects.requireNonNull(
                slotRepository, "Slot repository must not be null.");
        this.appointmentRepository = Objects.requireNonNull(
                appointmentRepository, "Appointment repository must not be null.");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null.");
    }

    public Appointment book(UUID clientId, UUID professionalId, UUID slotId) {
        Objects.requireNonNull(clientId, "Client ID must not be null.");
        Objects.requireNonNull(professionalId, "Professional ID must not be null.");
        Objects.requireNonNull(slotId, "Slot ID must not be null.");

        if (clientRepository.findById(clientId).isEmpty()) {
            throw new IllegalArgumentException("Client does not exist.");
        }

        if (professionalRepository.findById(professionalId).isEmpty()) {
            throw new IllegalArgumentException("Professional does not exist.");
        }

        // Use the same lock order as AvailabilityService: slots, then appointments.
        // Keep the availability checks and save inside the same critical section.
        synchronized (slotRepository) {
            synchronized (appointmentRepository) {
                AvailabilitySlot slot = slotRepository.findById(slotId)
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Slot does not exist."));

                validateSlot(slot, professionalId);

                boolean occupied = appointmentRepository.findAll().stream()
                        .anyMatch(appointment -> appointment.slotId().equals(slotId)
                                && appointment.status() == AppointmentStatus.CONFIRMED);

                if (occupied) {
                    throw new IllegalArgumentException("Slot is already booked.");
                }

                // Create the confirmed record only after every check succeeds.
                Appointment appointment = new Appointment(
                        nextAppointmentId(),
                        nextBookingCode(),
                        clientId,
                        slotId,
                        AppointmentStatus.CONFIRMED);

                // The appointment occupies the slot; its published flag stays true.
                return appointmentRepository.save(appointment);
            }
        }
    }

    // Include both statuses and historical appointments belonging to this client.
    public List<AppointmentSummary> findByClientId(UUID clientId) {
        Objects.requireNonNull(clientId, "Client ID must not be null.");
        if (clientRepository.findById(clientId).isEmpty()) {
            throw new IllegalArgumentException("Client does not exist.");
        }

        // Preserve the lock order already used by bookings and availability queries.
        synchronized (slotRepository) {
            synchronized (appointmentRepository) {
                return appointmentRepository.findAll().stream()
                        .filter(appointment -> appointment.clientId().equals(clientId))
                        .map(this::toSummary)
                        .sorted(Comparator.comparing(summary -> summary.start().toInstant()))
                        .toList();
            }
        }
    }

    private AppointmentSummary toSummary(Appointment appointment) {
        AvailabilitySlot slot = slotRepository.findById(appointment.slotId())
                .orElseThrow(() -> new IllegalStateException(
                        "Appointment slot does not exist."));
        Professional professional = professionalRepository.findById(slot.professionalId())
                .orElseThrow(() -> new IllegalStateException(
                        "Appointment professional does not exist."));

        // Express the same instants in the professional's currently configured zone.
        ZonedDateTime start = slot.start().withZoneSameInstant(professional.timeZone());
        ZonedDateTime end = slot.end().withZoneSameInstant(professional.timeZone());
        return new AppointmentSummary(appointment.id(), appointment.bookingCode(),
                professional.id(), professional.name(), start, end, appointment.status());
    }

    private void validateSlot(AvailabilitySlot slot, UUID professionalId) {
        if (!slot.professionalId().equals(professionalId)) {
            throw new IllegalArgumentException(
                    "Slot does not belong to this professional.");
        }

        if (!slot.published()) {
            throw new IllegalArgumentException("Slot is not published.");
        }

        if (!slot.start().toInstant().isAfter(clock.instant())) {
            throw new IllegalArgumentException("Slot must start in the future.");
        }
    }

    // Called while holding the appointment repository lock.
    private UUID nextAppointmentId() {
        UUID id = UUID.randomUUID();
        while (appointmentRepository.findById(id).isPresent()) {
            id = UUID.randomUUID();
        }
        return id;
    }

    // Keep booking codes unique across confirmed and cancelled appointments.
    private String nextBookingCode() {
        String code = "APT-" + UUID.randomUUID();
        while (appointmentRepository.findByBookingCode(code).isPresent()) {
            code = "APT-" + UUID.randomUUID();
        }
        return code;
    }
}