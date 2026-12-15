package com.appointments.domain;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ClientTest {

    @Test
    void rejectsMissingRequiredFields() {
        UUID id = UUID.randomUUID();
        Assertions.assertThrows(NullPointerException.class,
                () -> new Client(null, "Joe", "joe@example.com"));
        Assertions.assertThrows(NullPointerException.class,
                () -> new Client(id, null, "joe@example.com"));
        Assertions.assertThrows(NullPointerException.class,
                () -> new Client(id, "Joe", null));
    }

    @ParameterizedTest
    @EmptySource
    @ValueSource(strings = {" ", "\t", "\n"})
    void rejectsBlankNames(String name) {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Client(UUID.randomUUID(), name, "joe@example.com"));
    }

    @ParameterizedTest
    @EmptySource
    @ValueSource(strings = {" ", "\t", "\n"})
    void rejectsBlankEmails(String email) {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Client(UUID.randomUUID(), "Joe", email));
    }
}
