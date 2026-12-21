package com.appointments.repository.jdbc;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// RDBMS task 1 (C in ACID): "withdraw a slot and cancel its confirmed appointment"
// needs two UPDATE statements. A failure between them must not leave half of the change.
// Runs on H2 always and on PostgreSQL when APPOINTMENTS_DB_URL is set.
class TransactionConsistencyTest {

    private static final String SIMULATED_CRASH = "Simulated crash between the two statements";

    // Step 1 withdraws the slot; step 2 cancels its confirmed appointment.
    private static void withdrawAndCancel(
            JdbcExecutor executor, UUID slotId, Runnable betweenSteps) {
        executor.execute(BookedSlotFixture.WITHDRAW_SLOT, slotId);
        betweenSteps.run();
        executor.execute(BookedSlotFixture.CANCEL_CONFIRMED_APPOINTMENTS, slotId);
    }

    private static void crash() {
        throw new IllegalStateException(SIMULATED_CRASH);
    }

    @ParameterizedTest
    @ValueSource(strings = {DemoDatabase.H2, DemoDatabase.POSTGRES})
    void withoutTransactionAFailureLeavesAWithdrawnSlotWithAConfirmedAppointment(String kind) {
        try (DemoDatabase database = DemoDatabase.open(kind)) {
            JdbcExecutor executor = database.executor();
            BookedSlotFixture fixture = BookedSlotFixture.create(executor, true);
            try {
                // Auto-commit: step 1 is already permanent when the crash happens.
                IllegalStateException failure = Assertions.assertThrows(IllegalStateException.class,
                        () -> withdrawAndCancel(executor, fixture.slotId,
                                TransactionConsistencyTest::crash));

                Assertions.assertEquals(SIMULATED_CRASH, failure.getMessage());
                Assertions.assertFalse(fixture.slotPublished());
                Assertions.assertEquals(1, fixture.confirmedAppointments());
                Assertions.assertEquals(1, fixture.ruleViolations());
            } finally {
                fixture.delete();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {DemoDatabase.H2, DemoDatabase.POSTGRES})
    void withTransactionAFailureRollsBackBothSteps(String kind) {
        try (DemoDatabase database = DemoDatabase.open(kind)) {
            JdbcExecutor executor = database.executor();
            BookedSlotFixture fixture = BookedSlotFixture.create(executor, true);
            try {
                Assertions.assertThrows(IllegalStateException.class,
                        () -> executor.inTransaction(transaction -> {
                            withdrawAndCancel(transaction, fixture.slotId,
                                    TransactionConsistencyTest::crash);
                            return null;
                        }));

                Assertions.assertTrue(fixture.slotPublished());
                Assertions.assertEquals(1, fixture.confirmedAppointments());
                Assertions.assertEquals(0, fixture.ruleViolations());
            } finally {
                fixture.delete();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {DemoDatabase.H2, DemoDatabase.POSTGRES})
    void withTransactionASuccessCommitsBothSteps(String kind) {
        try (DemoDatabase database = DemoDatabase.open(kind)) {
            JdbcExecutor executor = database.executor();
            BookedSlotFixture fixture = BookedSlotFixture.create(executor, true);
            try {
                executor.inTransaction(transaction -> {
                    withdrawAndCancel(transaction, fixture.slotId, () -> { });
                    return null;
                });

                Assertions.assertFalse(fixture.slotPublished());
                Assertions.assertEquals(0, fixture.confirmedAppointments());
                Assertions.assertEquals(0, fixture.ruleViolations());
            } finally {
                fixture.delete();
            }
        }
    }
}
