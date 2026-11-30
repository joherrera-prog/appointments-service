package com.appointments.web;

import com.appointments.domain.AvailabilitySlot;
import com.appointments.service.AvailabilityService;
import com.appointments.service.ProfessionalService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/professionals/{professionalId}/availability")
public class AvailabilityController {

    private final AvailabilityService availabilityService;
    private final ProfessionalService professionalService;

    public AvailabilityController(
            AvailabilityService availabilityService,
            ProfessionalService professionalService) {
        this.availabilityService = availabilityService;
        this.professionalService = professionalService;
    }

    @PostMapping
    public AvailabilitySlotResponse publish(
            @PathVariable("professionalId") UUID professionalId,
            @RequestHeader("X-Professional-Id") UUID actingProfessionalId,
            @RequestBody PublishAvailabilityRequest request) {

        // This header simulates the actor for local testing.
        // It is caller-supplied data, not an authenticated identity.
        if (!actingProfessionalId.equals(professionalId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Professionals can only publish in their own calendar.");
        }

        requireProfessional(professionalId);
        if (request.start() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Slot start must not be null.");
        }

        // Publication can create a new slot or republish a withdrawn slot.
        // Return 200 OK with the resulting representation in either case.
        AvailabilitySlot published = availabilityService.publish(
                actingProfessionalId, professionalId, request.start());
        return AvailabilitySlotResponse.from(published);
    }

    @GetMapping
    public List<AvailabilitySlotResponse> findAvailable(
            @PathVariable("professionalId") UUID professionalId) {
        requireProfessional(professionalId);

        // The service filters and sorts the slots; this maps them to response DTOs.
        return availabilityService.findAvailable(professionalId).stream()
                .map(slot -> AvailabilitySlotResponse.from(slot))
                .toList();
    }

    private void requireProfessional(UUID professionalId) {
        // Translate a missing HTTP resource into a 404 response.
        if (professionalService.findById(professionalId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Professional does not exist.");
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleInvalidInput(IllegalArgumentException exception) {
        // Return validation failures, such as past or duplicate slots, as HTTP 400.
        return Map.of("message", exception.getMessage());
    }
}
