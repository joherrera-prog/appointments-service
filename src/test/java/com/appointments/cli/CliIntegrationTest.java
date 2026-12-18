package com.appointments.cli;

import com.appointments.repository.Repositories;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

// These tests exercise the public commands with real services and repositories.
// Protect and restore the process streams used by the interactive terminal.
@ResourceLock("SYSTEM_IN")
@ResourceLock("SYSTEM_OUT")
@ResourceLock("SYSTEM_ERR")
class CliIntegrationTest {

    private InputStream originalInput;
    private PrintStream originalOutput;
    private PrintStream originalError;
    private PrintStream capturedOutput;
    private PrintStream capturedError;
    private ByteArrayOutputStream output;
    private ByteArrayOutputStream error;
    private CommandLine commandLine;

    @BeforeEach
    void captureTerminal() {
        originalInput = System.in;
        originalOutput = System.out;
        originalError = System.err;
        output = new ByteArrayOutputStream();
        error = new ByteArrayOutputStream();
        capturedOutput = new PrintStream(output, true, StandardCharsets.UTF_8);
        capturedError = new PrintStream(error, true, StandardCharsets.UTF_8);
        System.setOut(capturedOutput);
        System.setErr(capturedError);
        commandLine = SchedulerCommand.createCommandLine();
    }

    @AfterEach
    void restoreTerminal() {
        System.setIn(originalInput);
        System.setOut(originalOutput);
        System.setErr(originalError);
        capturedOutput.close();
        capturedError.close();
    }

    @Test
    void completeWorkflowSharesStateAndRejectsDoubleBooking() {
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Tattoo artist"));
        String professionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe Herrera",
                "--email", "joe@example.com"));
        String clientId = printedId("Client ID");
        ZonedDateTime start = ZonedDateTime.now(ZoneId.of("America/Mexico_City"))
                .plusDays(2).withHour(10).withMinute(0).withSecond(0).withNano(0);

        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", start.toString()));
        String slotId = printedId("Slot ID");
        Assertions.assertTrue(stdout().contains("Availability published."));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 1"));
        Assertions.assertTrue(stdout().contains(slotId));

        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        Assertions.assertTrue(stdout().contains("Appointment confirmed."));
        Assertions.assertNotNull(UUID.fromString(printedId("Appointment ID")));
        Assertions.assertTrue(stdout().contains("Booking code: APT-"));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
        String bookingCode = stdout().lines()
                .filter(line -> line.startsWith("Booking code: "))
                .findFirst().orElseThrow();
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Appointments: 1"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Professional: Tattoo artist"));
        Assertions.assertTrue(stdout().contains("Professional ID: " + professionalId));
        Assertions.assertTrue(stdout().contains("Start: " + start));
        Assertions.assertTrue(stdout().contains("End: " + start.plusHours(1)));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
        Assertions.assertEquals(0, execute("client", "register", "--name", "Ana",
                "--email", "ana@example.com"));
        String otherClientId = printedId("Client ID");
        Assertions.assertEquals(0, execute("appointment", "list", "--client", otherClientId));
        Assertions.assertTrue(stdout().contains("Appointments: 0"));
        Assertions.assertFalse(stdout().contains(bookingCode));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 0"));
        Assertions.assertEquals(1, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        Assertions.assertTrue(stderr().contains("Slot is already booked."));
        Assertions.assertFalse(stdout().contains("Appointment confirmed."));
    }

    @Test
    void registeredClientsCanBeFoundAfterOtherCommands() {
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe Herrera",
                "--email", "joe@example.com"));
        String id = printedId("Client ID");
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Artist"));
        Assertions.assertEquals(0, execute("client", "show", id));
        Assertions.assertTrue(stdout().contains("Name: Joe Herrera"));
        Assertions.assertTrue(stdout().contains("Email: joe@example.com"));
        Assertions.assertTrue(stdout().contains(id));
    }

    @Test
    void professionalsUseTheRequestedZoneAndResetToDefaultForTheNextCommand() {
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Paris artist",
                "--time-zone", "Europe/Paris"));
        String id = printedId("Professional ID");
        Assertions.assertEquals(0, execute("professional", "show", id));
        Assertions.assertTrue(stdout().contains("Time zone: Europe/Paris"));
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Mexico artist"));
        Assertions.assertTrue(stdout().contains("Time zone: America/Mexico_City"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"client", "professional"})
    void unknownPeopleReturnFailureWithoutInventingARecord(String group) {
        Assertions.assertEquals(1, execute(group, "show", UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("not found."));
        Assertions.assertFalse(stdout().contains("ID:"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "client register --name Joe",
        "client register --email joe@example.com",
        "professional register",
        "availability list",
        "calendar list",
        "calendar delete",
        "calendar delete --professional 00000000-0000-0000-0000-000000000001",
        "calendar delete --appointment 00000000-0000-0000-0000-000000000002",
        "calendar cancel",
        "calendar cancel --professional 00000000-0000-0000-0000-000000000001",
        "calendar cancel --appointment 00000000-0000-0000-0000-000000000002",
        "calendar list --date 2026-12-02",
        "availability withdraw",
        "availability withdraw --professional 00000000-0000-0000-0000-000000000001",
        "availability withdraw --slot 00000000-0000-0000-0000-000000000003",
        "availability publish --professional 00000000-0000-0000-0000-000000000001",
        "appointment book",
        "appointment list",
        "appointment reschedule",
        "appointment cancel",
        "appointment cancel --client 00000000-0000-0000-0000-000000000001",
        "appointment cancel --appointment 00000000-0000-0000-0000-000000000002",
        "appointment reschedule --client 00000000-0000-0000-0000-000000000001 --appointment 00000000-0000-0000-0000-000000000002",
        "appointment reschedule --client 00000000-0000-0000-0000-000000000001 --slot 00000000-0000-0000-0000-000000000003",
        "appointment reschedule --appointment 00000000-0000-0000-0000-000000000002 --slot 00000000-0000-0000-0000-000000000003",
        "client show",
        "professional show"})
    void missingRequiredArgumentsReturnUsageErrors(String command) {
        Assertions.assertEquals(2, execute(command.split(" ")));
        Assertions.assertFalse(stderr().isBlank());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "client show invalid-id",
        "appointment list --client invalid-id",
        "appointment cancel --client invalid-id --appointment 00000000-0000-0000-0000-000000000002",
        "appointment cancel --client 00000000-0000-0000-0000-000000000001 --appointment invalid-id",
        "appointment reschedule --client invalid-id --appointment 00000000-0000-0000-0000-000000000002 --slot 00000000-0000-0000-0000-000000000003",
        "appointment reschedule --client 00000000-0000-0000-0000-000000000001 --appointment invalid-id --slot 00000000-0000-0000-0000-000000000003",
        "appointment reschedule --client 00000000-0000-0000-0000-000000000001 --appointment 00000000-0000-0000-0000-000000000002 --slot invalid-id",
        "professional show invalid-id",
        "availability list --professional invalid-id",
        "calendar list --professional invalid-id",
        "calendar delete --professional invalid-id --appointment 00000000-0000-0000-0000-000000000002",
        "calendar delete --professional 00000000-0000-0000-0000-000000000001 --appointment invalid-id",
        "calendar cancel --professional invalid-id --appointment 00000000-0000-0000-0000-000000000002",
        "calendar cancel --professional 00000000-0000-0000-0000-000000000001 --appointment invalid-id",
        "calendar list --professional 00000000-0000-0000-0000-000000000001 --date tomorrow",
        "calendar list --professional 00000000-0000-0000-0000-000000000001 --date 2026-02-30",
        "calendar list --professional 00000000-0000-0000-0000-000000000001 --status PENDING",
        "availability withdraw --professional invalid-id --slot 00000000-0000-0000-0000-000000000003",
        "availability withdraw --professional 00000000-0000-0000-0000-000000000001 --slot invalid-id",
        "professional register --name Artist --time-zone Mars/Olympus",
        "availability publish --professional 00000000-0000-0000-0000-000000000001 --start tomorrow"})
    void malformedIdsZonesAndDatesReturnUsageErrors(String command) {
        Assertions.assertEquals(2, execute(command.split(" ")));
        Assertions.assertFalse(stderr().isBlank());
    }

    @Test
    void requiredOptionsAreNotReusedFromThePreviousRegistration() {
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        String existingId = printedId("Client ID");

        Assertions.assertEquals(2, execute("client", "register", "--email", "ana@example.com"));
        Assertions.assertFalse(stdout().contains("Client ID:"));
        Assertions.assertEquals(0, execute("client", "show", existingId));
        Assertions.assertTrue(stdout().contains("Name: Joe"));
    }

    @Test
    void businessErrorsReturnFailureAndTheNextCommandStillWorks() {
        Assertions.assertEquals(1, execute("client", "register", "--name", " ",
                "--email", "joe@example.com"));
        Assertions.assertTrue(stderr().contains("Client name must not be blank."));
        Assertions.assertEquals(1, execute("availability", "list", "--professional",
                UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("Professional does not exist."));
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        Assertions.assertTrue(stdout().contains("Client ID:"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"client", "professional", "availability", "appointment", "calendar"})
    void commandGroupsOfferUsage(String group) {
        Assertions.assertEquals(0, execute(group));
        Assertions.assertTrue(stdout().contains("Usage:"));
        Assertions.assertTrue(stdout().contains(group));
    }

    @Test
    void rootOffersHelpVersionAndUnknownCommandFeedback() {
        Assertions.assertEquals(0, execute("--help"));
        Assertions.assertTrue(stdout().contains("Usage: appointments"));
        Assertions.assertEquals(0, execute("--version"));
        Assertions.assertTrue(stdout().contains("Appointment Scheduler"));
        Assertions.assertEquals(2, execute("unknown-command"));
        Assertions.assertFalse(stderr().isBlank());
    }

    @Test
    void independentApplicationInstancesDoNotShareInMemoryRecords() {
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        String id = printedId("Client ID");
        commandLine = SchedulerCommand.createCommandLine();

        Assertions.assertEquals(1, execute("client", "show", id));
        Assertions.assertTrue(stderr().contains("Client not found."));
    }

    @Test
    void jdbcStorageKeepsRecordsAcrossApplicationInstances() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1;INIT=RUNSCRIPT FROM 'classpath:db/h2-schema.sql'");
        commandLine = SchedulerCommand.createCommandLine(Repositories.jdbc(dataSource));
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        String id = printedId("Client ID");

        commandLine = SchedulerCommand.createCommandLine(Repositories.jdbc(dataSource));

        Assertions.assertEquals(0, execute("client", "show", id));
        Assertions.assertTrue(stdout().contains("joe@example.com"));
    }

    @Test
    void interactiveSessionPreservesQuotesEscapesAndRecoversFromInputErrors() throws Exception {
        String script = String.join("\n",
                "",
                "client register --name \"Joe Herrera\" --email joe@example.com",
                "professional register --name 'Tattoo artist'",
                "professional register --name Tattoo\\ artist",
                "professional register --name \"Artist \\\"Joe\\\"\"",
                "professional register --name \"\"",
                "professional register --name \"Unclosed",
                "professional register --name unfinished\\",
                "unknown-command",
                "professional register --name Recovered",
                "exit",
                "professional register --name NeverExecuted",
                "");
        runSession(script);

        Assertions.assertTrue(stdout().contains("Name: Joe Herrera"));
        Assertions.assertTrue(stdout().contains("Name: Tattoo artist"));
        Assertions.assertTrue(stdout().contains("Name: Artist \"Joe\""));
        Assertions.assertTrue(stdout().contains("Invalid input:"));
        Assertions.assertTrue(stderr().contains("Professional name must not be blank."));
        Assertions.assertTrue(stdout().contains("Name: Recovered"));
        Assertions.assertFalse(stdout().contains("Name: NeverExecuted"));
        Assertions.assertTrue(stdout().contains("Session closed. In-memory data is not saved."));
    }

    @Test
    void separateInteractiveSessionsResetTheirRecords() throws Exception {
        runSession("client register --name Joe --email joe@example.com\nquit\n");
        String id = printedId("Client ID");
        output.reset();
        error.reset();

        runSession("client show " + id + "\nexit\n");

        Assertions.assertTrue(stderr().contains("Client not found."));
        Assertions.assertTrue(stdout().contains("Session closed."));
    }

    @Test
    void endOfInputClosesTheInteractiveSession() throws Exception {
        runSession("professional register --name Artist\n");
        Assertions.assertTrue(stdout().contains("Name: Artist"));
        Assertions.assertTrue(stdout().contains("Session closed."));
    }

    @Test
    void listingAnUnknownClientsAppointmentsReturnsAnError() {
        Assertions.assertEquals(1, execute("appointment", "list", "--client",
                UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("Client does not exist."));
        Assertions.assertFalse(stdout().contains("Appointments:"));
    }

    @Test
    void appointmentHelpDescribesQueriesReschedulingAndCancellation() {
        Assertions.assertEquals(0, execute("appointment", "--help"));
        Assertions.assertTrue(stdout().contains("list"));
        Assertions.assertTrue(stdout().contains("reschedule"));
        Assertions.assertEquals(0, execute("appointment", "list", "--help"));
        Assertions.assertTrue(stdout().contains("--client"));
        Assertions.assertEquals(0, execute("appointment", "reschedule", "--help"));
        Assertions.assertTrue(stdout().contains("--client"));
        Assertions.assertTrue(stdout().contains("--appointment"));
        Assertions.assertTrue(stdout().contains("--slot"));
        Assertions.assertEquals(0, execute("appointment", "cancel", "--help"));
        Assertions.assertTrue(stdout().contains("--client"));
        Assertions.assertTrue(stdout().contains("--appointment"));
    }

    @Test
    void reschedulingKeepsTheBookingCodeReleasesTheOldSlotAndChecksOwnership() {
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Artist"));
        String professionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        String clientId = printedId("Client ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Ana",
                "--email", "ana@example.com"));
        String otherClientId = printedId("Client ID");
        ZonedDateTime firstStart = ZonedDateTime.now(ZoneId.of("America/Mexico_City"))
                .plusDays(2).withHour(10).withMinute(0).withSecond(0).withNano(0);
        ZonedDateTime newStart = firstStart.plusHours(1);
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", firstStart.toString()));
        String firstSlotId = printedId("Slot ID");
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", newStart.toString()));
        String newSlotId = printedId("Slot ID");
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", firstSlotId));
        String appointmentId = printedId("Appointment ID");
        String bookingCode = stdout().lines()
                .filter(line -> line.startsWith("Booking code: ")).findFirst().orElseThrow();

        Assertions.assertEquals(0, execute("appointment", "reschedule", "--client", clientId,
                "--appointment", appointmentId, "--slot", newSlotId));
        Assertions.assertTrue(stdout().contains("Appointment rescheduled."));
        Assertions.assertEquals(appointmentId, printedId("Appointment ID"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Slot ID: " + newSlotId));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 1"));
        Assertions.assertTrue(stdout().contains(firstSlotId));
        Assertions.assertFalse(stdout().contains(newSlotId));

        Assertions.assertEquals(1, execute("appointment", "reschedule", "--client", otherClientId,
                "--appointment", appointmentId, "--slot", firstSlotId));
        Assertions.assertTrue(stderr().contains("Appointment does not belong to this client."));
        Assertions.assertEquals(1, execute("appointment", "reschedule", "--client", clientId,
                "--appointment", appointmentId, "--slot", UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("Slot does not exist."));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Start: " + newStart));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Appointment ID: " + appointmentId));

        Assertions.assertEquals(1, execute("appointment", "book", "--client", otherClientId,
                "--professional", professionalId, "--slot", newSlotId));
        Assertions.assertTrue(stderr().contains("Slot is already booked."));
        Assertions.assertEquals(0, execute("appointment", "book", "--client", otherClientId,
                "--professional", professionalId, "--slot", firstSlotId));
    }

    @Test
    void cancellationRetainsHistoryAndRepeatedCancellationDoesNotAffectAReplacementBooking() {
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Artist"));
        String professionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        String clientId = printedId("Client ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Ana",
                "--email", "ana@example.com"));
        String otherClientId = printedId("Client ID");
        ZonedDateTime start = ZonedDateTime.now(ZoneId.of("America/Mexico_City"))
                .plusDays(2).withHour(10).withMinute(0).withSecond(0).withNano(0);
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", start.toString()));
        String slotId = printedId("Slot ID");
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        String appointmentId = printedId("Appointment ID");
        String bookingCode = stdout().lines()
                .filter(line -> line.startsWith("Booking code: ")).findFirst().orElseThrow();

        Assertions.assertEquals(1, execute("appointment", "cancel", "--client", otherClientId,
                "--appointment", appointmentId));
        Assertions.assertTrue(stderr().contains("Appointment does not belong to this client."));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
        Assertions.assertEquals(1, execute("appointment", "cancel", "--client", clientId,
                "--appointment", UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("Appointment does not exist."));

        Assertions.assertEquals(0, execute("appointment", "cancel", "--client", clientId,
                "--appointment", appointmentId));
        Assertions.assertTrue(stdout().contains("Appointment cancelled."));
        Assertions.assertEquals(appointmentId, printedId("Appointment ID"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Slot ID: " + slotId));
        Assertions.assertTrue(stdout().contains("Status: CANCELLED"));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Appointments: 1"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Status: CANCELLED"));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 1"));
        Assertions.assertTrue(stdout().contains(slotId));

        Assertions.assertEquals(0, execute("appointment", "book", "--client", otherClientId,
                "--professional", professionalId, "--slot", slotId));
        String replacementId = printedId("Appointment ID");
        Assertions.assertNotEquals(appointmentId, replacementId);
        Assertions.assertEquals(0, execute("appointment", "cancel", "--client", clientId,
                "--appointment", appointmentId));
        Assertions.assertEquals(appointmentId, printedId("Appointment ID"));
        Assertions.assertTrue(stdout().contains("Status: CANCELLED"));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 0"));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", otherClientId));
        Assertions.assertTrue(stdout().contains("Appointment ID: " + replacementId));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
    }

    @Test
    void availabilityHelpDescribesWithdrawalAndItsRequiredOptions() {
        Assertions.assertEquals(0, execute("availability", "--help"));
        Assertions.assertTrue(stdout().contains("withdraw"));
        Assertions.assertEquals(0, execute("availability", "withdraw", "--help"));
        Assertions.assertTrue(stdout().contains("--professional"));
        Assertions.assertTrue(stdout().contains("--slot"));
    }

    @Test
    void withdrawalChecksOwnershipAndBookingsAndPreservesCancelledHistory() {
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Artist"));
        String professionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Other"));
        String otherProfessionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        String clientId = printedId("Client ID");
        ZonedDateTime start = ZonedDateTime.now(ZoneId.of("America/Mexico_City"))
                .plusDays(2).withHour(10).withMinute(0).withSecond(0).withNano(0);
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", start.toString()));
        String slotId = printedId("Slot ID");

        Assertions.assertEquals(1, execute("availability", "withdraw", "--professional",
                otherProfessionalId, "--slot", slotId));
        Assertions.assertTrue(stderr().contains("Slot does not belong to this professional."));
        Assertions.assertEquals(1, execute("availability", "withdraw", "--professional",
                professionalId, "--slot", UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("Slot does not exist."));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 1"));
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        String appointmentId = printedId("Appointment ID");
        String bookingCode = stdout().lines()
                .filter(line -> line.startsWith("Booking code: ")).findFirst().orElseThrow();

        Assertions.assertEquals(1, execute("availability", "withdraw", "--professional",
                professionalId, "--slot", slotId));
        Assertions.assertTrue(stderr().contains(
                "A slot with a confirmed appointment cannot be withdrawn."));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
        Assertions.assertEquals(0, execute("appointment", "cancel", "--client", clientId,
                "--appointment", appointmentId));
        Assertions.assertEquals(0, execute("availability", "withdraw", "--professional",
                professionalId, "--slot", slotId));
        Assertions.assertTrue(stdout().contains("Availability withdrawn."));
        Assertions.assertEquals(slotId, printedId("Slot ID"));
        Assertions.assertEquals(0, execute("availability", "withdraw", "--professional",
                professionalId, "--slot", slotId));
        Assertions.assertEquals(slotId, printedId("Slot ID"));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 0"));
        Assertions.assertEquals(1, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        Assertions.assertTrue(stderr().contains("Slot is not published."));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Appointments: 1"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Status: CANCELLED"));

        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", start.toString()));
        Assertions.assertEquals(slotId, printedId("Slot ID"));
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        Assertions.assertNotEquals(appointmentId, printedId("Appointment ID"));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Appointments: 2"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Status: CANCELLED"));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
    }

    @Test
    void calendarHelpExplainsQueriesAndProfessionalActions() {
        Assertions.assertEquals(0, execute("calendar", "list", "--help"));
        Assertions.assertTrue(stdout().contains("--professional"));
        Assertions.assertTrue(stdout().contains("--date"));
        Assertions.assertTrue(stdout().contains("--status"));
        Assertions.assertTrue(stdout().replaceAll("\\s+", " ").contains("time zone"));
        Assertions.assertEquals(0, execute("calendar", "--help"));
        Assertions.assertTrue(stdout().contains("cancel"));
        Assertions.assertTrue(stdout().contains("delete"));
        Assertions.assertEquals(0, execute("calendar", "cancel", "--help"));
        Assertions.assertTrue(stdout().contains("--professional"));
        Assertions.assertTrue(stdout().contains("--appointment"));
        Assertions.assertEquals(0, execute("calendar", "delete", "--help"));
        Assertions.assertTrue(stdout().contains("--professional"));
        Assertions.assertTrue(stdout().contains("--appointment"));
    }

    @Test
    void calendarRejectsUnknownProfessionals() {
        Assertions.assertEquals(1, execute("calendar", "list", "--professional",
                UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("Professional does not exist."));
        Assertions.assertFalse(stdout().contains("Calendar appointments:"));
    }

    @Test
    void calendarFiltersUseLocalDatesStatusesAndResetBetweenCommands() {
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Artist"));
        String professionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Other"));
        String otherProfessionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe Herrera",
                "--email", "joe@example.com"));
        String clientId = printedId("Client ID");
        ZonedDateTime start = ZonedDateTime.now(ZoneId.of("America/Mexico_City"))
                .plusDays(2).withHour(23).withMinute(0).withSecond(0).withNano(0);
        ZonedDateTime utcStart = start.withZoneSameInstant(ZoneId.of("UTC"));
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", utcStart.toString()));
        String firstSlotId = printedId("Slot ID");
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", utcStart.plusHours(1).toString()));
        String secondSlotId = printedId("Slot ID");
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                otherProfessionalId, "--start", utcStart.toString()));
        String otherSlotId = printedId("Slot ID");
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", firstSlotId));
        String firstId = printedId("Appointment ID");
        String bookingCode = stdout().lines()
                .filter(line -> line.startsWith("Booking code: ")).findFirst().orElseThrow();
        Assertions.assertEquals(0, execute("appointment", "cancel", "--client", clientId,
                "--appointment", firstId));
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", secondSlotId));
        String secondId = printedId("Appointment ID");
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", otherProfessionalId, "--slot", otherSlotId));
        String otherId = printedId("Appointment ID");

        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 2"));
        Assertions.assertTrue(stdout().contains(firstId));
        Assertions.assertTrue(stdout().contains(secondId));
        Assertions.assertFalse(stdout().contains(otherId));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Client ID: " + clientId));
        Assertions.assertTrue(stdout().contains("Client: Joe Herrera"));
        Assertions.assertTrue(stdout().contains("Start: " + start));
        Assertions.assertTrue(stdout().contains("End: " + start.plusHours(1)));
        Assertions.assertTrue(stdout().contains("Status: CANCELLED"));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));

        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--date", start.toLocalDate().toString()));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 1"));
        Assertions.assertTrue(stdout().contains(firstId));
        Assertions.assertFalse(stdout().contains(secondId));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--status", "CONFIRMED"));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 1"));
        Assertions.assertTrue(stdout().contains(secondId));
        Assertions.assertFalse(stdout().contains(firstId));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--date", start.toLocalDate().toString(), "--status", "CONFIRMED"));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 0"));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--date", start.toLocalDate().toString(), "--status", "CANCELLED"));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 1"));
        Assertions.assertTrue(stdout().contains(firstId));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 2"));
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Empty"));
        String emptyId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", emptyId));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 0"));
    }

    @Test
    void professionalCancellationChecksTheCalendarRetainsHistoryAndAllowsWithdrawal() {
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Artist"));
        String professionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Other"));
        String otherProfessionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        String clientId = printedId("Client ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Ana",
                "--email", "ana@example.com"));
        String otherClientId = printedId("Client ID");
        ZonedDateTime start = ZonedDateTime.now(ZoneId.of("America/Mexico_City"))
                .plusDays(2).withHour(10).withMinute(0).withSecond(0).withNano(0);
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", start.toString()));
        String slotId = printedId("Slot ID");
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        String appointmentId = printedId("Appointment ID");
        String bookingCode = stdout().lines()
                .filter(line -> line.startsWith("Booking code: ")).findFirst().orElseThrow();

        Assertions.assertEquals(1, execute("calendar", "cancel", "--professional", otherProfessionalId,
                "--appointment", appointmentId));
        Assertions.assertTrue(stderr().contains(
                "Appointment does not belong to this professional's calendar."));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
        Assertions.assertEquals(1, execute("calendar", "cancel", "--professional", professionalId,
                "--appointment", UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("Appointment does not exist."));

        Assertions.assertEquals(0, execute("calendar", "cancel", "--professional", professionalId,
                "--appointment", appointmentId));
        Assertions.assertTrue(stdout().contains("Appointment cancelled."));
        Assertions.assertEquals(appointmentId, printedId("Appointment ID"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertTrue(stdout().contains("Client ID: " + clientId));
        Assertions.assertTrue(stdout().contains("Slot ID: " + slotId));
        Assertions.assertTrue(stdout().contains("Status: CANCELLED"));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Status: CANCELLED"));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--status", "CANCELLED"));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 1"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 1"));
        Assertions.assertEquals(0, execute("availability", "withdraw", "--professional", professionalId,
                "--slot", slotId));
        Assertions.assertEquals(0, execute("calendar", "cancel", "--professional", professionalId,
                "--appointment", appointmentId));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 0"));

        Assertions.assertEquals(0, execute("availability", "publish", "--professional", professionalId,
                "--start", start.toString()));
        Assertions.assertEquals(slotId, printedId("Slot ID"));
        Assertions.assertEquals(0, execute("appointment", "book", "--client", otherClientId,
                "--professional", professionalId, "--slot", slotId));
        String replacementId = printedId("Appointment ID");
        Assertions.assertEquals(0, execute("calendar", "cancel", "--professional", professionalId,
                "--appointment", appointmentId));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--status", "CONFIRMED"));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 1"));
        Assertions.assertTrue(stdout().contains(replacementId));
        Assertions.assertFalse(stdout().contains(appointmentId));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--status", "CANCELLED"));
        Assertions.assertTrue(stdout().contains(bookingCode));
    }

    @Test
    void deletionRequiresACancelledOwnedRecordAndPreservesPeopleAndAvailability() {
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Artist"));
        String professionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("professional", "register", "--name", "Other"));
        String otherProfessionalId = printedId("Professional ID");
        Assertions.assertEquals(0, execute("client", "register", "--name", "Joe",
                "--email", "joe@example.com"));
        String clientId = printedId("Client ID");
        ZonedDateTime start = ZonedDateTime.now(ZoneId.of("America/Mexico_City"))
                .plusDays(2).withHour(10).withMinute(0).withSecond(0).withNano(0);
        Assertions.assertEquals(0, execute("availability", "publish", "--professional",
                professionalId, "--start", start.toString()));
        String slotId = printedId("Slot ID");
        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        String appointmentId = printedId("Appointment ID");
        String bookingCode = stdout().lines()
                .filter(line -> line.startsWith("Booking code: ")).findFirst().orElseThrow();

        Assertions.assertEquals(1, execute("calendar", "delete", "--professional", professionalId,
                "--appointment", appointmentId));
        Assertions.assertTrue(stderr().contains("Only cancelled appointments can be deleted."));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Status: CONFIRMED"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertEquals(0, execute("calendar", "cancel", "--professional", professionalId,
                "--appointment", appointmentId));
        Assertions.assertEquals(1, execute("calendar", "delete", "--professional", otherProfessionalId,
                "--appointment", appointmentId));
        Assertions.assertTrue(stderr().contains(
                "Appointment does not belong to this professional's calendar."));
        Assertions.assertEquals(1, execute("calendar", "delete", "--professional", professionalId,
                "--appointment", UUID.randomUUID().toString()));
        Assertions.assertTrue(stderr().contains("Appointment does not exist."));

        Assertions.assertEquals(0, execute("calendar", "delete", "--professional", professionalId,
                "--appointment", appointmentId));
        Assertions.assertTrue(stdout().contains("Cancelled appointment deleted."));
        Assertions.assertEquals(appointmentId, printedId("Appointment ID"));
        Assertions.assertTrue(stdout().contains(bookingCode));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 0"));
        Assertions.assertFalse(stdout().contains(appointmentId));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--date", start.toLocalDate().toString(), "--status", "CANCELLED"));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 0"));
        Assertions.assertEquals(0, execute("appointment", "list", "--client", clientId));
        Assertions.assertTrue(stdout().contains("Appointments: 0"));
        Assertions.assertEquals(0, execute("professional", "show", professionalId));
        Assertions.assertTrue(stdout().contains("Name: Artist"));
        Assertions.assertEquals(0, execute("client", "show", clientId));
        Assertions.assertTrue(stdout().contains("Name: Joe"));
        Assertions.assertEquals(0, execute("availability", "list", "--professional", professionalId));
        Assertions.assertTrue(stdout().contains("Available slots: 1"));
        Assertions.assertTrue(stdout().contains(slotId));

        Assertions.assertEquals(0, execute("appointment", "book", "--client", clientId,
                "--professional", professionalId, "--slot", slotId));
        String replacementId = printedId("Appointment ID");
        Assertions.assertNotEquals(appointmentId, replacementId);
        Assertions.assertEquals(1, execute("calendar", "delete", "--professional", professionalId,
                "--appointment", appointmentId));
        Assertions.assertTrue(stderr().contains("Appointment does not exist."));
        Assertions.assertEquals(0, execute("calendar", "list", "--professional", professionalId,
                "--status", "CONFIRMED"));
        Assertions.assertTrue(stdout().contains("Calendar appointments: 1"));
        Assertions.assertTrue(stdout().contains(replacementId));
    }

    private int execute(String... arguments) {
        output.reset();
        error.reset();
        return commandLine.execute(arguments);
    }

    private void runSession(String script) throws Exception {
        System.setIn(new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8)));
        new ConsoleSession(Repositories.inMemory()).start();
    }

    private String printedId(String label) {
        Matcher matcher = Pattern.compile(Pattern.quote(label) + ": ([0-9a-f-]{36})")
                .matcher(stdout());
        Assertions.assertTrue(matcher.find(), "Expected an ID after " + label);
        return UUID.fromString(matcher.group(1)).toString();
    }

    private String stdout() {
        return output.toString(StandardCharsets.UTF_8);
    }

    private String stderr() {
        return error.toString(StandardCharsets.UTF_8);
    }
}
