package com.appointments.repository.jdbc;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.domain.AvailabilitySlot;
import com.appointments.domain.Client;
import com.appointments.domain.Professional;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcAppointmentRepositoryTest {

    private JdbcAppointmentRepository repository;
    private Client client;
    private AvailabilitySlot nine;
    private AvailabilitySlot ten;

    @BeforeEach
    void createRepository() {
        JdbcExecutor executor = H2TestDatabase.newExecutor();
        ZoneId zone = ZoneId.of("America/Mexico_City");
        Professional ruiz = new JdbcProfessionalRepository(executor)
                .save(new Professional(UUID.randomUUID(), "Dr. Ruiz", zone));
        client = new JdbcClientRepository(executor)
                .save(new Client(UUID.randomUUID(), "Ana", "ana@example.com"));
        JdbcAvailabilitySlotRepository slots = new JdbcAvailabilitySlotRepository(executor);
        nine = slots.save(new AvailabilitySlot(UUID.randomUUID(), ruiz.id(),
                ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone), true));
        ten = slots.save(new AvailabilitySlot(UUID.randomUUID(), ruiz.id(),
                ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, zone), true));
        repository = new JdbcAppointmentRepository(executor);
    }

    private Appointment confirmed(String code, AvailabilitySlot slot) {
        return new Appointment(
                UUID.randomUUID(), code, client.id(), slot.id(), AppointmentStatus.CONFIRMED);
    }

    @Test
    void saveThenFindByIdAndBookingCode() {
        Appointment appointment = repository.save(confirmed("APT-001", nine));

        Assertions.assertEquals(Optional.of(appointment), repository.findById(appointment.id()));
        Assertions.assertEquals(Optional.of(appointment), repository.findByBookingCode("APT-001"));
        Assertions.assertTrue(repository.findByBookingCode("APT-404").isEmpty());
    }

    @Test
    void rescheduleAndCancelArePersisted() {
        Appointment appointment = repository.save(confirmed("APT-001", nine));

        repository.save(appointment.reschedule(ten.id()));
        Assertions.assertEquals(ten.id(), repository.findById(appointment.id()).orElseThrow().slotId());

        repository.save(appointment.cancel());
        Assertions.assertEquals(AppointmentStatus.CANCELLED,
                repository.findById(appointment.id()).orElseThrow().status());
    }

    @Test
    void findAllIsOrderedByBookingCode() {
        Appointment second = repository.save(confirmed("APT-002", ten));
        Appointment first = repository.save(confirmed("APT-001", nine));

        Assertions.assertEquals(List.of(first, second), repository.findAll());
    }

    @Test
    void duplicateBookingCodeIsRejected() {
        repository.save(confirmed("APT-001", nine));

        Assertions.assertThrows(DataAccessException.class,
                () -> repository.save(confirmed("APT-001", ten)));
    }

    @Test
    void deleteByIdReturnsTrueOnlyOnce() {
        Appointment appointment = repository.save(confirmed("APT-001", nine));

        Assertions.assertTrue(repository.deleteById(appointment.id()));
        Assertions.assertFalse(repository.deleteById(appointment.id()));
        Assertions.assertTrue(repository.findById(appointment.id()).isEmpty());
    }

    @Test
    void nullArgumentsAreRejected() {
        Assertions.assertThrows(NullPointerException.class, () -> repository.save(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.findById(null));
        Assertions.assertThrows(NullPointerException.class,
                () -> repository.findByBookingCode(null));
        Assertions.assertThrows(NullPointerException.class, () -> repository.deleteById(null));
    }
}
