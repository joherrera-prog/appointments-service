package com.appointments;

import com.appointments.domain.Appointment;
import com.appointments.domain.AvailabilitySlot;
import com.appointments.domain.Client;
import com.appointments.domain.Professional;
import com.appointments.repository.AppointmentRepository;
import com.appointments.repository.AvailabilitySlotRepository;
import com.appointments.repository.ClientRepository;
import com.appointments.repository.ProfessionalRepository;
import com.appointments.repository.memory.InMemoryAppointmentRepository;
import com.appointments.repository.memory.InMemoryAvailabilitySlotRepository;
import com.appointments.repository.memory.InMemoryClientRepository;
import com.appointments.repository.memory.InMemoryProfessionalRepository;
import com.appointments.service.AppointmentService;
import com.appointments.service.AvailabilityService;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// Enable automatic configuration and component discovery.
@SpringBootApplication
public class App {

    public static void main(String[] args) {
        // Create the shared in-memory repositories used by both services.
        ClientRepository clientRepository = new InMemoryClientRepository();
        ProfessionalRepository professionalRepository =
                new InMemoryProfessionalRepository();
        AvailabilitySlotRepository slotRepository =
                new InMemoryAvailabilitySlotRepository();
        AppointmentRepository appointmentRepository =
                new InMemoryAppointmentRepository();

        // Use a real clock to obtain the current instant.
        Clock clock = Clock.systemUTC();

        // Both services must receive the same repositories.
        AvailabilityService availabilityService = new AvailabilityService(
                professionalRepository, slotRepository, appointmentRepository, clock);

        AppointmentService appointmentService = new AppointmentService(
                clientRepository,
                professionalRepository,
                slotRepository,
                appointmentRepository,
                clock);

        // Register the professional.
        Professional professional = new Professional(
                UUID.randomUUID(),
                "Tattoo artist",
                ZoneId.of("America/Mexico_City"));
        professionalRepository.save(professional);

        // Register the client before attempting to book an appointment.
        Client client = new Client(
                UUID.randomUUID(), "Joe", "joe@example.com");
        clientRepository.save(client);

        // Select tomorrow at 10:00 in the professional's time zone.
        ZonedDateTime start = ZonedDateTime.now(clock)
                .withZoneSameInstant(professional.timeZone())
                .plusDays(1)
                .withHour(10)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);

        // Publish the professional's availability.
        AvailabilitySlot publishedSlot = availabilityService.publish(
                professional.id(), professional.id(), start);

        System.out.println("Professional: " + professional.name());
        System.out.println("Client: " + client.name());
        System.out.println("Start: " + publishedSlot.start());
        System.out.println("End: " + publishedSlot.end());

        System.out.println("Available slots before booking: "
                + availabilityService.findAvailable(professional.id()).size());

        // Reserve the published slot for the registered client.
        Appointment appointment = appointmentService.book(
                client.id(), professional.id(), publishedSlot.id());

        System.out.println("Appointment ID: " + appointment.id());
        System.out.println("Booking code: " + appointment.bookingCode());
        System.out.println("Status: " + appointment.status());

        System.out.println("Available slots after booking: "
                + availabilityService.findAvailable(professional.id()).size());

        // Attempt to reserve the same slot again.
        try {
            appointmentService.book(
                    client.id(), professional.id(), publishedSlot.id());
        } catch (IllegalArgumentException exception) {
            System.out.println("Second booking rejected: " + exception.getMessage());
        }

        System.out.println("Stored appointments: "
                + appointmentRepository.findAll().size());
        // Start Spring and the embedded HTTP server.
        SpringApplication.run(App.class, args);
    }
}