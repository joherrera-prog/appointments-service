package com.appointments.domain;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AppointmentTest {

    private final UUID id = UUID.randomUUID();
    private final UUID clientId = UUID.randomUUID();
    private final UUID slotId = UUID.randomUUID();

    @Test
    void rejectsMissingRequiredFields() {
        Assertions.assertThrows(NullPointerException.class,
                () -> new Appointment(null, "APT-1", clientId, slotId,
                        AppointmentStatus.CONFIRMED));
        Assertions.assertThrows(NullPointerException.class,
                () -> new Appointment(id, null, clientId, slotId,
                        AppointmentStatus.CONFIRMED));
        Assertions.assertThrows(NullPointerException.class,
                () -> new Appointment(id, "APT-1", null, slotId,
                        AppointmentStatus.CONFIRMED));
        Assertions.assertThrows(NullPointerException.class,
                () -> new Appointment(id, "APT-1", clientId, null,
                        AppointmentStatus.CONFIRMED));
        Assertions.assertThrows(NullPointerException.class,
                () -> new Appointment(id, "APT-1", clientId, slotId, null));
    }

    @ParameterizedTest
    @EmptySource
    @ValueSource(strings = {" ", "\t", "\n"})
    void rejectsBlankBookingCodes(String code) {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Appointment(id, code, clientId, slotId,
                        AppointmentStatus.CONFIRMED));
    }

    @Test
    void cancellationPreservesIdentityAndLeavesOriginalConfirmed() {
        Appointment original = confirmed();
        Appointment cancelled = original.cancel();

        Assertions.assertEquals(new Appointment(id, "APT-1", clientId,
                slotId, AppointmentStatus.CANCELLED), cancelled);
        Assertions.assertEquals(AppointmentStatus.CONFIRMED, original.status());
        Assertions.assertEquals(cancelled, cancelled.cancel());
    }

    @Test
    void reschedulingChangesOnlyTheSlotAndLeavesOriginalUnchanged() {
        Appointment original = confirmed();
        UUID nextSlotId = UUID.randomUUID();
        Appointment moved = original.reschedule(nextSlotId);

        Assertions.assertEquals(new Appointment(id, "APT-1", clientId,
                nextSlotId, AppointmentStatus.CONFIRMED), moved);
        Assertions.assertEquals(slotId, original.slotId());
    }

    @Test
    void cancelledAppointmentsCannotBeRescheduled() {
        Appointment cancelled = confirmed().cancel();
        UUID nextSlotId = UUID.randomUUID();

        Assertions.assertThrows(IllegalStateException.class,
                () -> cancelled.reschedule(nextSlotId));
        Assertions.assertEquals(slotId, cancelled.slotId());
        Assertions.assertEquals(AppointmentStatus.CANCELLED, cancelled.status());
    }

    @Test
    void reschedulingRequiresATargetSlot() {
        Appointment original = confirmed();
        Assertions.assertThrows(NullPointerException.class,
                () -> original.reschedule(null));
        Assertions.assertEquals(slotId, original.slotId());
    }

    private Appointment confirmed() {
        return new Appointment(id, "APT-1", clientId, slotId, AppointmentStatus.CONFIRMED);
    }
}
