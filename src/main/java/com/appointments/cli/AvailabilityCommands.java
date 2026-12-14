package com.appointments.cli;

import com.appointments.domain.AvailabilitySlot;
import com.appointments.service.AvailabilityService;
import java.io.PrintWriter;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

@Command(
        name = "availability",
        mixinStandardHelpOptions = true,
        description = "Publish, withdraw and view appointment availability.")
public final class AvailabilityCommands implements Runnable {

    @Spec
    private CommandSpec spec;

    private final AvailabilityService availabilityService;

    public AvailabilityCommands(AvailabilityService availabilityService) {
        this.availabilityService = Objects.requireNonNull(
                availabilityService, "Availability service must not be null.");
    }

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(
            name = "publish",
            mixinStandardHelpOptions = true,
            description = "Publish a one-hour slot in the professional's own calendar.")
    public int publish(
            @Option(names = "--professional", required = true,
                    paramLabel = "PROFESSIONAL_ID") UUID professionalId,
            @Option(names = "--start", required = true,
                    paramLabel = "DATE_TIME",
                    description = "Start with an offset, e.g. 2026-12-02T10:00:00-06:00.")
            ZonedDateTime start) {

        // This local demo acts as the specified professional; there is no login yet.
        AvailabilitySlot slot = availabilityService.publish(
                professionalId, professionalId, start);

        spec.commandLine().getOut().println("Availability published.");
        printSlot(slot);
        return 0;
    }

    @Command(
            name = "withdraw",
            mixinStandardHelpOptions = true,
            description = "Withdraw your slot when it has no confirmed appointment.")
    public int withdraw(
            @Option(names = "--professional", required = true,
                    paramLabel = "PROFESSIONAL_ID") UUID professionalId,
            @Option(names = "--slot", required = true,
                    paramLabel = "SLOT_ID") UUID slotId) {

        AvailabilitySlot slot = availabilityService.withdraw(professionalId, slotId);
        spec.commandLine().getOut().println("Availability withdrawn.");
        printSlot(slot);
        return 0;
    }

    @Command(
            name = "list",
            mixinStandardHelpOptions = true,
            description = "List future, published and unoccupied slots.")
    public int list(
            @Option(names = "--professional", required = true,
                    paramLabel = "PROFESSIONAL_ID") UUID professionalId) {

        List<AvailabilitySlot> slots =
                availabilityService.findAvailable(professionalId);

        PrintWriter out = spec.commandLine().getOut();
        out.println("Available slots: " + slots.size());

        for (AvailabilitySlot slot : slots) {
            printSlot(slot);
            out.println();
        }

        return 0;
    }

    private void printSlot(AvailabilitySlot slot) {
        PrintWriter out = spec.commandLine().getOut();
        out.println("Slot ID: " + slot.id());
        out.println("Professional ID: " + slot.professionalId());
        out.println("Start: " + slot.start());
        out.println("End: " + slot.end());
    }
}