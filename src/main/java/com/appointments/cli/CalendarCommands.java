package com.appointments.cli;

import com.appointments.domain.Appointment;
import com.appointments.domain.AppointmentStatus;
import com.appointments.service.ProfessionalCalendarService;
import com.appointments.service.dto.ProfessionalCalendarEntry;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(
        name = "calendar",
        mixinStandardHelpOptions = true,
        description = "View and manage professional calendar appointments.")
public final class CalendarCommands implements Runnable {

    private final ProfessionalCalendarService calendarService;

    public CalendarCommands(ProfessionalCalendarService calendarService) {
        this.calendarService = Objects.requireNonNull(
                calendarService, "Calendar service must not be null.");
    }

    @Override
    public void run() {
        new CommandLine(this).usage(System.out);
    }

    @Command(
            name = "cancel",
            mixinStandardHelpOptions = true,
            description = "Cancel an appointment in your professional calendar, keeping its history.")
    public int cancel(
            @Option(names = "--professional", required = true,
                    paramLabel = "PROFESSIONAL_ID") UUID professionalId,
            @Option(names = "--appointment", required = true,
                    paramLabel = "APPOINTMENT_ID") UUID appointmentId) {

        Appointment appointment = calendarService.cancel(professionalId, appointmentId);
        System.out.println("Appointment cancelled.");
        System.out.println("Appointment ID: " + appointment.id());
        System.out.println("Booking code: " + appointment.bookingCode());
        System.out.println("Client ID: " + appointment.clientId());
        System.out.println("Slot ID: " + appointment.slotId());
        System.out.println("Status: " + appointment.status());
        return 0;
    }

    @Command(
            name = "delete",
            mixinStandardHelpOptions = true,
            description = "Permanently delete a cancelled appointment from your calendar.")
    public int delete(
            @Option(names = "--professional", required = true,
                    paramLabel = "PROFESSIONAL_ID") UUID professionalId,
            @Option(names = "--appointment", required = true,
                    paramLabel = "APPOINTMENT_ID") UUID appointmentId) {

        Appointment deleted = calendarService.deleteCancelled(professionalId, appointmentId);
        System.out.println("Cancelled appointment deleted.");
        System.out.println("Appointment ID: " + deleted.id());
        System.out.println("Booking code: " + deleted.bookingCode());
        return 0;
    }

    @Command(
            name = "list",
            mixinStandardHelpOptions = true,
            description = "List calendar appointments, optionally filtering by date and status.")
    public int list(
            @Option(names = "--professional", required = true,
                    paramLabel = "PROFESSIONAL_ID") UUID professionalId,
            @Option(names = "--date", paramLabel = "YYYY-MM-DD",
                    description = "Appointment start date in the professional's time zone.")
            LocalDate date,
            @Option(names = "--status", paramLabel = "STATUS",
                    description = "CONFIRMED or CANCELLED; omit to include both.")
            AppointmentStatus status) {

        List<ProfessionalCalendarEntry> appointments =
                calendarService.findAppointments(professionalId, date, status);
        System.out.println("Calendar appointments: " + appointments.size());
        for (ProfessionalCalendarEntry appointment : appointments) {
            System.out.println("Appointment ID: " + appointment.id());
            System.out.println("Booking code: " + appointment.bookingCode());
            System.out.println("Client ID: " + appointment.clientId());
            System.out.println("Client: " + appointment.clientName());
            System.out.println("Start: " + appointment.start());
            System.out.println("End: " + appointment.end());
            System.out.println("Status: " + appointment.status());
            System.out.println();
        }
        return 0;
    }
}
