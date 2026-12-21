package com.appointments.cli;

import com.appointments.repository.AppointmentRepository;
import com.appointments.repository.AvailabilitySlotRepository;
import com.appointments.repository.ClientRepository;
import com.appointments.repository.ProfessionalRepository;
import com.appointments.repository.Repositories;
import com.appointments.service.AppointmentService;
import com.appointments.service.AvailabilityService;
import com.appointments.service.ClientService;
import com.appointments.service.ProfessionalService;
import com.appointments.service.ProfessionalCalendarService;
import java.io.IOException;
import java.time.Clock;
import java.util.logging.Level;
import java.util.logging.Logger;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

@Command(
        name = "appointments",
        mixinStandardHelpOptions = true,
        version = "Appointment Scheduler 1.0.0-SNAPSHOT",
        subcommands = CommandLine.HelpCommand.class,
        description = "Manage professional availability and appointment bookings.")
public final class SchedulerCommand implements Runnable {

    private static final Logger LOG = Logger.getLogger(SchedulerCommand.class.getName());

    // Keep a strong reference: java.util.logging may discard a logger nobody holds.
    private static final Logger POOL_LOG = Logger.getLogger("com.zaxxer.hikari");

    @Spec
    private CommandSpec spec;

    public static void main(String[] args) throws IOException {
        // Show only pool warnings, so pool start-up lines do not clutter every command.
        POOL_LOG.setLevel(Level.WARNING);

        // Close the repositories before exiting so a connection pool shuts down cleanly.
        int exitCode;
        try (Repositories repositories = Repositories.fromEnvironment(System.getenv())) {
            if (args.length == 0) {
                new ConsoleSession(repositories).start();
                return;
            }
            exitCode = createCommandLine(repositories).execute(args);
        }
        System.exit(exitCode);
    }

    @Override
    public void run() {
        spec.commandLine().getOut().println("Type 'help' to see the available commands.");
    }

    // Keep the in-memory wiring as the default for tests and quick demos.
    static CommandLine createCommandLine() {
        return createCommandLine(Repositories.inMemory());
    }

    static CommandLine createCommandLine(Repositories repositories) {
        // Share the same repositories between every service.
        ClientRepository clientRepository = repositories.clients();
        ProfessionalRepository professionalRepository = repositories.professionals();
        AvailabilitySlotRepository slotRepository = repositories.slots();
        AppointmentRepository appointmentRepository = repositories.appointments();

        Clock clock = Clock.systemUTC();

        // Connect the services to those same repositories.
        ClientService clientService = new ClientService(clientRepository);
        ProfessionalService professionalService =
                new ProfessionalService(professionalRepository);
        AvailabilityService availabilityService = new AvailabilityService(
                professionalRepository, slotRepository, appointmentRepository, clock);

        // Register the command groups.
        CommandLine commandLine = new CommandLine(new SchedulerCommand());

        commandLine.addSubcommand("client", new ClientCommands(clientService));
        commandLine.addSubcommand(
                "professional", new ProfessionalCommands(professionalService));
        commandLine.addSubcommand(
                "availability", new AvailabilityCommands(availabilityService));

        commandLine.setExecutionExceptionHandler((exception, command, parseResult) -> {
            LOG.log(Level.FINE, "Command failed: " + command.getCommandName(), exception);
            command.getErr().println("Error: " + exception.getMessage());
            return 1;
        });

        AppointmentService appointmentService = new AppointmentService(
                clientRepository,
                professionalRepository,
                slotRepository,
                appointmentRepository,
                clock);

        commandLine.addSubcommand(
                "appointment", new AppointmentCommands(appointmentService));

        ProfessionalCalendarService calendarService = new ProfessionalCalendarService(
                clientRepository, professionalRepository, slotRepository, appointmentRepository);
        commandLine.addSubcommand("calendar", new CalendarCommands(calendarService));

        return commandLine;
    }
}