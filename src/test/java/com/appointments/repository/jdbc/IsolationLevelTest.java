package com.appointments.repository.jdbc;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

// RDBMS task 2: booking and withdrawing the same slot at the same time, on two connections.
// Each transaction checks a rule and then writes a different row, so neither one sees the
// other's write (write skew). Only SERIALIZABLE detects it. PostgreSQL only: skipped
// unless APPOINTMENTS_DB_URL is set.
class IsolationLevelTest {

    private static final String SERIALIZATION_FAILURE = "40001";
    private static final long TIMEOUT_SECONDS = 10;

    // Both transactions have finished their checks before either one writes.
    private final CyclicBarrier bothChecked = new CyclicBarrier(2);

    private Void book(JdbcExecutor transaction, BookedSlotFixture fixture) {
        boolean published = transaction.findOne(
                "SELECT published FROM availability_slots WHERE id = ?",
                resultSet -> resultSet.getBoolean(1), fixture.slotId).orElseThrow();
        long confirmed = fixture.count(transaction, BookedSlotFixture.COUNT_CONFIRMED_APPOINTMENTS);
        if (!published || confirmed > 0) {
            throw new IllegalStateException("Slot is not available.");
        }
        awaitOtherTransaction();
        fixture.insertConfirmedAppointment(transaction);
        return null;
    }

    private Void withdraw(JdbcExecutor transaction, BookedSlotFixture fixture) {
        long confirmed = fixture.count(transaction, BookedSlotFixture.COUNT_CONFIRMED_APPOINTMENTS);
        if (confirmed > 0) {
            throw new IllegalStateException("A slot with a confirmed appointment cannot be withdrawn.");
        }
        awaitOtherTransaction();
        transaction.execute(BookedSlotFixture.WITHDRAW_SLOT, fixture.slotId);
        return null;
    }

    private void awaitOtherTransaction() {
        try {
            bothChecked.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting", e);
        } catch (BrokenBarrierException | TimeoutException e) {
            throw new IllegalStateException("The other transaction did not reach its write", e);
        }
    }

    // Run both transactions concurrently and return the failures (empty when both commit).
    private List<RuntimeException> runConcurrently(
            JdbcExecutor executor, int isolationLevel, BookedSlotFixture fixture)
            throws InterruptedException {
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            List<Future<Void>> outcomes = List.of(
                    threads.submit(() -> executor.inTransaction(isolationLevel,
                            transaction -> book(transaction, fixture))),
                    threads.submit(() -> executor.inTransaction(isolationLevel,
                            transaction -> withdraw(transaction, fixture))));
            List<RuntimeException> failures = new ArrayList<>();
            for (Future<Void> outcome : outcomes) {
                try {
                    outcome.get(TIMEOUT_SECONDS * 2, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    failures.add((RuntimeException) e.getCause());
                } catch (TimeoutException e) {
                    throw new IllegalStateException("Transaction did not finish", e);
                }
            }
            return failures;
        } finally {
            threads.shutdownNow();
        }
    }

    private void assertWriteSkew(int isolationLevel) throws InterruptedException {
        try (DemoDatabase database = DemoDatabase.open(DemoDatabase.POSTGRES)) {
            JdbcExecutor executor = database.executor();
            BookedSlotFixture fixture = BookedSlotFixture.create(executor, false);
            try {
                List<RuntimeException> failures = runConcurrently(executor, isolationLevel, fixture);

                Assertions.assertEquals(List.of(), failures);
                Assertions.assertFalse(fixture.slotPublished());
                Assertions.assertEquals(1, fixture.confirmedAppointments());
                Assertions.assertEquals(1, fixture.ruleViolations());
            } finally {
                fixture.delete();
            }
        }
    }

    @Test
    void readCommittedLetsBothTransactionsCommit() throws InterruptedException {
        assertWriteSkew(Connection.TRANSACTION_READ_COMMITTED);
    }

    @Test
    void repeatableReadAlsoLetsBothTransactionsCommit() throws InterruptedException {
        // PostgreSQL's REPEATABLE READ is snapshot isolation: it stops lost updates on the
        // same row, but not two transactions writing different rows.
        assertWriteSkew(Connection.TRANSACTION_REPEATABLE_READ);
    }

    @Test
    void serializableRejectsOneTransaction() throws InterruptedException {
        try (DemoDatabase database = DemoDatabase.open(DemoDatabase.POSTGRES)) {
            JdbcExecutor executor = database.executor();
            BookedSlotFixture fixture = BookedSlotFixture.create(executor, false);
            try {
                List<RuntimeException> failures = runConcurrently(
                        executor, Connection.TRANSACTION_SERIALIZABLE, fixture);

                Assertions.assertEquals(1, failures.size());
                DataAccessException failure =
                        Assertions.assertInstanceOf(DataAccessException.class, failures.get(0));
                Assertions.assertEquals(Optional.of(SERIALIZATION_FAILURE), failure.sqlState());
                Assertions.assertEquals(0, fixture.ruleViolations());
            } finally {
                fixture.delete();
            }
        }
    }
}
