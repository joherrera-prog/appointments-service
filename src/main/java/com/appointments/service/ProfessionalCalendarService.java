package com.appointments.service;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.domain.AvailabilitySlot;
import com.appointments.domain.Client;
import com.appointments.domain.Professional;
import com.appointments.repository.AppointmentRepository;
import com.appointments.repository.AvailabilitySlotRepository;
import com.appointments.repository.ClientRepository;
import com.appointments.repository.ProfessionalRepository;
import com.appointments.service.dto.ProfessionalCalendarEntry;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// Coordinate queries and actions in a registered professional's appointment calendar.
public final class ProfessionalCalendarService {

    private final ClientRepository clientRepository;
    private final ProfessionalRepository professionalRepository;
    private final AvailabilitySlotRepository slotRepository;
    private final AppointmentRepository appointmentRepository;

    public ProfessionalCalendarService(
            ClientRepository clientRepository,
            ProfessionalRepository professionalRepository,
            AvailabilitySlotRepository slotRepository,
            AppointmentRepository appointmentRepository) {
        this.clientRepository = Objects.requireNonNull(
                clientRepository, "Client repository must not be null.");
        this.professionalRepository = Objects.requireNonNull(
                professionalRepository, "Professional repository must not be null.");
        this.slotRepository = Objects.requireNonNull(
                slotRepository, "Slot repository must not be null.");
        this.appointmentRepository = Objects.requireNonNull(
                appointmentRepository, "Appointment repository must not be null.");
    }

    // A professional may cancel only appointments linked to their own slots.
    public Appointment cancel(UUID professionalId, UUID appointmentId) {
        Objects.requireNonNull(professionalId, "Professional ID must not be null.");
        Objects.requireNonNull(appointmentId, "Appointment ID must not be null.");
        if (professionalRepository.findById(professionalId).isEmpty()) {
            throw new IllegalArgumentException("Professional does not exist.");
        }

        // Serialize with client cancellation, booking, rescheduling and withdrawal.
        synchronized (slotRepository) {
            synchronized (appointmentRepository) {
                Appointment appointment = findOwnedAppointment(professionalId, appointmentId);
                if (appointment.status() == AppointmentStatus.CANCELLED) {
                    return appointment;
                }

                // Keep identity and history; availability follows the stored status.
                // Publication stays unchanged so the owner can withdraw the released slot.
                return appointmentRepository.save(appointment.cancel());
            }
        }
    }

    // Only cancelled history in the acting professional's own calendar may be deleted.
    public Appointment deleteCancelled(UUID professionalId, UUID appointmentId) {
        Objects.requireNonNull(professionalId, "Professional ID must not be null.");
        Objects.requireNonNull(appointmentId, "Appointment ID must not be null.");
        if (professionalRepository.findById(professionalId).isEmpty()) {
            throw new IllegalArgumentException("Professional does not exist.");
        }

        synchronized (slotRepository) {
            synchronized (appointmentRepository) {
                Appointment appointment = findOwnedAppointment(professionalId, appointmentId);
                if (appointment.status() != AppointmentStatus.CANCELLED) {
                    throw new IllegalArgumentException(
                            "Only cancelled appointments can be deleted.");
                }
                // The repository removes both ID and booking-code indexes together.
                // Do not delete the client, professional or availability slot.
                if (!appointmentRepository.deleteById(appointmentId)) {
                    throw new IllegalStateException("Appointment could not be deleted.");
                }
                return appointment;
            }
        }
    }

    // Called while holding the slot and appointment repository locks.
    private Appointment findOwnedAppointment(UUID professionalId, UUID appointmentId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new IllegalArgumentException("Appointment does not exist."));
        AvailabilitySlot slot = slotRepository.findById(appointment.slotId())
                .orElseThrow(() -> new IllegalStateException("Appointment slot does not exist."));
        if (!slot.professionalId().equals(professionalId)) {
            throw new IllegalArgumentException(
                    "Appointment does not belong to this professional's calendar.");
        }
        return appointment;
    }

    // A null date or status leaves that filter unrestricted.
    public List<ProfessionalCalendarEntry> findAppointments(
            UUID professionalId, LocalDate date, AppointmentStatus status) {
        Objects.requireNonNull(professionalId, "Professional ID must not be null.");
        Professional professional = professionalRepository.findById(professionalId)
                .orElseThrow(() -> new IllegalArgumentException("Professional does not exist."));

        // Use the same lock order as booking, withdrawal and client queries.
        synchronized (slotRepository) {
            synchronized (appointmentRepository) {
                List<ProfessionalCalendarEntry> result = new ArrayList<>();
                for (Appointment appointment : appointmentRepository.findAll()) {
                    Optional<AvailabilitySlot> matchingSlot = slotRepository
                            .findById(appointment.slotId())
                            .filter(slot -> slot.professionalId().equals(professionalId));
                    if (matchingSlot.isEmpty()) {
                        continue;
                    }
                    if (status != null && appointment.status() != status) {
                        continue;
                    }
                    AvailabilitySlot slot = matchingSlot.orElseThrow();
                    ZonedDateTime start = slot.start().withZoneSameInstant(professional.timeZone());
                    if (date != null && !start.toLocalDate().equals(date)) {
                        continue;
                    }
                    Client client = clientRepository.findById(appointment.clientId())
                            .orElseThrow(() -> new IllegalStateException(
                                    "Appointment client does not exist."));
                    ZonedDateTime end = slot.end().withZoneSameInstant(professional.timeZone());
                    result.add(new ProfessionalCalendarEntry(appointment.id(),
                            appointment.bookingCode(), client.id(), client.name(),
                            start, end, appointment.status()));
                }
                result.sort(Comparator.comparing(entry -> entry.start().toInstant()));
                return List.copyOf(result);
            }
        }
    }
}
