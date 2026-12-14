package com.appointments.cli;

import com.appointments.domain.Professional;
import com.appointments.service.ProfessionalService;
import java.io.PrintWriter;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "professional",
        mixinStandardHelpOptions = true,
        description = "Register and view professionals.")
public final class ProfessionalCommands implements Runnable {

    @Spec
    private CommandSpec spec;

    private final ProfessionalService professionalService;

    public ProfessionalCommands(ProfessionalService professionalService) {
        this.professionalService = Objects.requireNonNull(
                professionalService, "Professional service must not be null.");
    }

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(
            name = "register",
            mixinStandardHelpOptions = true,
            description = "Register a professional and display their ID.")
    public int register(
            @Option(names = "--name", required = true) String name,
            @Option(names = "--time-zone", defaultValue = "America/Mexico_City",
                    description = "Professional's time zone (default: ${DEFAULT-VALUE}).")
            ZoneId timeZone) {

        Professional professional = professionalService.register(name, timeZone);
        printProfessional(professional);
        return 0;
    }

    @Command(
            name = "show",
            mixinStandardHelpOptions = true,
            description = "Find a professional by ID.")
    public int show(
            @Parameters(index = "0", paramLabel = "PROFESSIONAL_ID") UUID id) {

        Optional<Professional> professional = professionalService.findById(id);

        if (professional.isEmpty()) {
            spec.commandLine().getErr().println("Professional not found.");
            return 1;
        }

        printProfessional(professional.orElseThrow());
        return 0;
    }

    private void printProfessional(Professional professional) {
        PrintWriter out = spec.commandLine().getOut();
        out.println("Professional ID: " + professional.id());
        out.println("Name: " + professional.name());
        out.println("Time zone: " + professional.timeZone().getId());
    }
}