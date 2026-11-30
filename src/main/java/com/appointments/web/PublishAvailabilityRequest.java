package com.appointments.web;

import java.time.ZonedDateTime;

// Represent the start time supplied in the JSON request body.
public record PublishAvailabilityRequest(ZonedDateTime start) {
}
