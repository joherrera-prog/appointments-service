package com.appointments.domain;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AvailabilitySlotTest {

    private final UUID id = UUID.randomUUID();
    private final UUID professionalId = UUID.randomUUID();
    private final ZonedDateTime start = ZonedDateTime.parse(
            "2026-12-02T10:00:00-06:00[America/Mexico_City]");

    @Test
    void rejectsMissingRequiredFields() {
        Assertions.assertThrows(NullPointerException.class,
                () -> new AvailabilitySlot(null, professionalId, start, true));
        Assertions.assertThrows(NullPointerException.class,
                () -> new AvailabilitySlot(id, null, start, true));
        Assertions.assertThrows(NullPointerException.class,
                () -> new AvailabilitySlot(id, professionalId, null, true));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "2026-12-02T10:01:00Z",
        "2026-12-02T10:00:01Z",
        "2026-12-02T10:00:00.000000001Z"})
    void rejectsStartsOutsideAnExactHour(String value) {
        ZonedDateTime invalid = ZonedDateTime.parse(value);
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AvailabilitySlot(id, professionalId, invalid, true));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "2026-12-02T23:00:00-06:00[America/Mexico_City]",
        "2026-03-08T01:00:00-05:00[America/New_York]",
        "2026-11-01T01:00:00-04:00[America/New_York]"})
    void lastsOneElapsedHourAcrossMidnightAndDaylightSavingChanges(String value) {
        ZonedDateTime beginning = ZonedDateTime.parse(value);
        AvailabilitySlot slot = new AvailabilitySlot(id, professionalId, beginning, true);

        Assertions.assertEquals(Duration.ofHours(1),
                Duration.between(beginning.toInstant(), slot.end().toInstant()));
        Assertions.assertEquals(beginning.getZone(), slot.end().getZone());
    }

    @Test
    void publishAndWithdrawPreserveIdentityAndLeaveOriginalUnchanged() {
        AvailabilitySlot original = new AvailabilitySlot(id, professionalId, start, false);

        AvailabilitySlot published = original.publish();
        AvailabilitySlot withdrawn = published.withdraw();

        Assertions.assertFalse(original.published());
        Assertions.assertTrue(published.published());
        Assertions.assertEquals(new AvailabilitySlot(id, professionalId, start, true), published);
        Assertions.assertEquals(original, withdrawn);
        Assertions.assertTrue(published.published());
    }
}
