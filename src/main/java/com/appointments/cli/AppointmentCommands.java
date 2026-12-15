package com.appointments.cli;

import com.appointments.domain.Appointment;
import com.appointments.service.AppointmentService;
import com.appointments.service.dto.AppointmentSummary;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(
        name = "appointment",
        mixinStandardHelpOptions = true,
        description = "Book, view, reschedule and cancel appointments.")
public final class AppointmentCommands implements Runnable {

    private final AppointmentService appointmentService;

    public AppointmentCommands(AppointmentService appointmentService) {
        this.appointmentService = Objects.requireNonNull(
                appointmentService, "Appointment service must not be null.");
    }

    @Override
    public void run() {
        new CommandLine(this).usage(System.out);
    }

    @Command(
            name = "book",
            mixinStandardHelpOptions = true,
            description = "Book an available slot with automatic confirmation.")
    public int book(
            @Option(names = "--client", required = true,
                    paramLabel = "CLIENT_ID") UUID clientId,
            @Option(names = "--professional", required = true,
                    paramLabel = "PROFESSIONAL_ID") UUID professionalId,
            @Option(names = "--slot", required = true,
                    paramLabel = "SLOT_ID") UUID slotId) {

        // Delegate all booking checks and storage to the existing service.
        Appointment appointment = appointmentService.book(
                clientId, professionalId, slotId);

        System.out.println("Appointment confirmed.");
        printAppointment(appointment);
        return 0;
    }

    @Command(
            name = "reschedule",
            mixinStandardHelpOptions = true,
            description = "Move a confirmed appointment to another available slot.")
    public int reschedule(
            @Option(names = "--client", required = true,
                    paramLabel = "CLIENT_ID") UUID clientId,
            @Option(names = "--appointment", required = true,
                    paramLabel = "APPOINTMENT_ID") UUID appointmentId,
            @Option(names = "--slot", required = true,
                    paramLabel = "NEW_SLOT_ID") UUID newSlotId) {

        Appointment appointment = appointmentService.reschedule(clientId, appointmentId, newSlotId);
        System.out.println("Appointment rescheduled.");
        printAppointment(appointment);
        return 0;
    }

    @Command(
            name = "cancel",
            mixinStandardHelpOptions = true,
            description = "Cancel your appointment while keeping its record and booking code.")
    public int cancel(
            @Option(names = "--client", required = true,
                    paramLabel = "CLIENT_ID") UUID clientId,
            @Option(names = "--appointment", required = true,
                    paramLabel = "APPOINTMENT_ID") UUID appointmentId) {

        Appointment appointment = appointmentService.cancel(clientId, appointmentId);
        System.out.println("Appointment cancelled.");
        printAppointment(appointment);
        return 0;
    }

    @Command(
            name = "list",
            mixinStandardHelpOptions = true,
            description = "List a client's confirmed and cancelled appointments.")
    public int list(
            @Option(names = "--client", required = true,
                    paramLabel = "CLIENT_ID") UUID clientId) {

        List<AppointmentSummary> appointments = appointmentService.findByClientId(clientId);
        System.out.println("Appointments: " + appointments.size());
        for (AppointmentSummary appointment : appointments) {
            System.out.println("Appointment ID: " + appointment.id());
            System.out.println("Booking code: " + appointment.bookingCode());
            System.out.println("Professional ID: " + appointment.professionalId());
            System.out.println("Professional: " + appointment.professionalName());
            System.out.println("Start: " + appointment.start());
            System.out.println("End: " + appointment.end());
            System.out.println("Status: " + appointment.status());
            System.out.println();
        }
        return 0;
    }

    private void printAppointment(Appointment appointment) {
        System.out.println("Appointment ID: " + appointment.id());
        System.out.println("Booking code: " + appointment.bookingCode());
        System.out.println("Client ID: " + appointment.clientId());
        System.out.println("Slot ID: " + appointment.slotId());
        System.out.println("Status: " + appointment.status());
    }

}