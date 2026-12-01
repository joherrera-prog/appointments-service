package com.appointments.service.dto;

import com.appointments.domain.AppointmentStatus;
import java.time.ZonedDateTime;
import java.util.UUID;

// Read-only data assembled for appointment queries; it does not change stored records.
public record AppointmentSummary(
        UUID id,
        String bookingCode,
        UUID professionalId,
        String professionalName,
        ZonedDateTime start,
        ZonedDateTime end,
        AppointmentStatus status) {
}
