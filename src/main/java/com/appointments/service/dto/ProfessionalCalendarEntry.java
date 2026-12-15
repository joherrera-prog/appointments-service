package com.appointments.service.dto;

import com.appointments.domain.AppointmentStatus;
import java.time.ZonedDateTime;
import java.util.UUID;

// Read-only appointment details assembled for a professional's calendar.
public record ProfessionalCalendarEntry(
        UUID id,
        String bookingCode,
        UUID clientId,
        String clientName,
        ZonedDateTime start,
        ZonedDateTime end,
        AppointmentStatus status) {
}
