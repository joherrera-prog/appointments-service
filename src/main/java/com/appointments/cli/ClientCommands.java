package com.appointments.cli;

import com.appointments.domain.Client;
import com.appointments.service.ClientService;
import java.io.PrintWriter;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "client",
        mixinStandardHelpOptions = true,
        description = "Register and view clients.")
public final class ClientCommands implements Runnable {

    @Spec
    private CommandSpec spec;

    private final ClientService clientService;

    public ClientCommands(ClientService clientService) {
        this.clientService = Objects.requireNonNull(
                clientService, "Client service must not be null.");
    }

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(
            name = "register",
            mixinStandardHelpOptions = true,
            description = "Register a client and display their ID.")
    public int register(
            @Option(names = "--name", required = true) String name,
            @Option(names = "--email", required = true) String email) {

        Client client = clientService.register(name, email);
        printClient(client);
        return 0;
    }

    @Command(
            name = "show",
            mixinStandardHelpOptions = true,
            description = "Find a client by ID.")
    public int show(
            @Parameters(index = "0", paramLabel = "CLIENT_ID") UUID id) {

        Optional<Client> client = clientService.findById(id);

        if (client.isEmpty()) {
            spec.commandLine().getErr().println("Client not found.");
            return 1;
        }

        printClient(client.orElseThrow());
        return 0;
    }

    private void printClient(Client client) {
        PrintWriter out = spec.commandLine().getOut();
        out.println("Client ID: " + client.id());
        out.println("Name: " + client.name());
        out.println("Email: " + client.email());
    }
}