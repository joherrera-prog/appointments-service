package com.appointments.web;

import com.appointments.domain.AvailabilitySlot;
import java.time.ZonedDateTime;
import java.util.UUID;

// Include the calculated end time and zone ID in the HTTP response.
public record AvailabilitySlotResponse(
        UUID id,
        UUID professionalId,
        ZonedDateTime start,
        ZonedDateTime end,
        String timeZone,
        boolean published) {

    // Convert a domain record into the data returned by the API.
    public static AvailabilitySlotResponse from(AvailabilitySlot slot) {
        return new AvailabilitySlotResponse(
                slot.id(),
                slot.professionalId(),
                slot.start(),
                slot.end(),
                slot.start().getZone().getId(),
                slot.published());
    }
}
