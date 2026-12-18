package com.appointments.cli;

import com.appointments.repository.Repositories;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import picocli.CommandLine;

// Keep one application process open for multiple commands.
public final class ConsoleSession {

    private final Repositories repositories;

    public ConsoleSession(Repositories repositories) {
        this.repositories = Objects.requireNonNull(
                repositories, "Repositories must not be null.");
    }

    public void start() throws IOException {
        CommandLine commandLine = SchedulerCommand.createCommandLine(repositories);
        PrintWriter out = commandLine.getOut();

        out.println("Appointment Scheduler");
        out.println("Storage: " + repositories.storage());
        out.println("Type 'help' for usage or 'exit' to quit.");

        // Read complete lines from the terminal.
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8))) {

            while (true) {
                out.print("appointments> ");
                out.flush();

                String line = reader.readLine();

                // End the session when the input stream closes.
                if (line == null) {
                    break;
                }

                String[] arguments;
                try {
                    arguments = splitArguments(line);
                } catch (IllegalArgumentException exception) {
                    out.println("Invalid input: " + exception.getMessage());
                    continue;
                }

                // Ignore empty lines.
                if (arguments.length == 0) {
                    continue;
                }

                // Handle the commands that close the session.
                if (arguments.length == 1
                        && ("exit".equals(arguments[0])
                        || "quit".equals(arguments[0]))) {
                    break;
                }

                // Let picocli execute the command without closing the session.
                commandLine.execute(arguments);
            }
        }

        out.println("Session closed. In-memory data is not saved.");
    }

    // Preserve quoted text as a single argument.
    private static String[] splitArguments(String line) {
        List<String> arguments = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        char quote = 0;
        boolean escaped = false;
        boolean started = false;

        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);

            if (escaped) {
                current.append(character);
                escaped = false;
                started = true;
            } else if (character == '\\') {
                escaped = true;
                started = true;
            } else if (quote != 0) {
                if (character == quote) {
                    quote = 0;
                } else {
                    current.append(character);
                }
            } else if (character == '"' || character == '\'') {
                quote = character;
                started = true;
            } else if (Character.isWhitespace(character)) {
                if (started) {
                    arguments.add(current.toString());
                    current.setLength(0);
                    started = false;
                }
            } else {
                current.append(character);
                started = true;
            }
        }

        if (quote != 0 || escaped) {
            throw new IllegalArgumentException(
                    "Close all quotes and complete any backslash escape.");
        }

        if (started) {
            arguments.add(current.toString());
        }

        return arguments.toArray(String[]::new);
    }
}