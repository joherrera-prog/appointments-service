package com.appointments.cli;

import com.appointments.repository.ClientRepository;
import com.appointments.repository.ProfessionalRepository;
import com.appointments.repository.memory.InMemoryClientRepository;
import com.appointments.repository.memory.InMemoryProfessionalRepository;
import com.appointments.service.ClientService;
import com.appointments.service.ProfessionalService;
import java.io.IOException;
import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(
        name = "appointments",
        mixinStandardHelpOptions = true,
        version = "Appointment Scheduler 1.0.0-SNAPSHOT",
        subcommands = CommandLine.HelpCommand.class,
        description = "Manage professional availability and appointment bookings.")
public final class SchedulerCommand implements Runnable {

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            new ConsoleSession().start();
            return;
        }

        int exitCode = createCommandLine().execute(args);
        System.exit(exitCode);
    }

    @Override
    public void run() {
        System.out.println("Type 'help' to see the available commands.");
    }

    // Create the repositories and services once for each session.
    static CommandLine createCommandLine() {
        ClientRepository clientRepository = new InMemoryClientRepository();
        ClientService clientService = new ClientService(clientRepository);

        ProfessionalRepository professionalRepository =
                new InMemoryProfessionalRepository();
        ProfessionalService professionalService =
                new ProfessionalService(professionalRepository);

        CommandLine commandLine = new CommandLine(new SchedulerCommand());

        commandLine.addSubcommand("client", new ClientCommands(clientService));
        commandLine.addSubcommand(
                "professional", new ProfessionalCommands(professionalService));

        commandLine.setExecutionExceptionHandler((exception, command, parseResult) -> {
            command.getErr().println("Error: " + exception.getMessage());
            return 1;
        });

        return commandLine;
    }
}