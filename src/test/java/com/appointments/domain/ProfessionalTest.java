package com.appointments.domain;

import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ProfessionalTest {

    @Test
    void rejectsMissingRequiredFields() {
        UUID id = UUID.randomUUID();
        ZoneId zone = ZoneId.of("America/Mexico_City");
        Assertions.assertThrows(NullPointerException.class,
                () -> new Professional(null, "Artist", zone));
        Assertions.assertThrows(NullPointerException.class,
                () -> new Professional(id, null, zone));
        Assertions.assertThrows(NullPointerException.class,
                () -> new Professional(id, "Artist", null));
    }

    @ParameterizedTest
    @EmptySource
    @ValueSource(strings = {" ", "\t", "\n"})
    void rejectsBlankNames(String name) {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Professional(UUID.randomUUID(), name, ZoneId.of("UTC")));
    }
}
