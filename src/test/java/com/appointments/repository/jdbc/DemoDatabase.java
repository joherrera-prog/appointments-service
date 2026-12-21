package com.appointments.repository.jdbc;

import com.zaxxer.hikari.HikariDataSource;
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;

// A database for the RDBMS demonstrations: H2 in memory, or PostgreSQL when configured.
final class DemoDatabase implements AutoCloseable {

    static final String H2 = "H2";
    static final String POSTGRES = "PostgreSQL";

    private final JdbcExecutor executor;
    private final Runnable onClose;

    private DemoDatabase(JdbcExecutor executor, Runnable onClose) {
        this.executor = executor;
        this.onClose = onClose;
    }

    // Skips the calling test when PostgreSQL is requested but not configured.
    static DemoDatabase open(String kind) {
        if (H2.equals(kind)) {
            return new DemoDatabase(H2TestDatabase.newExecutor(), () -> { });
        }
        Optional<DatabaseSettings> settings = DatabaseSettings.fromEnvironment(System.getenv());
        Assumptions.assumeTrue(settings.isPresent(),
                "Set " + DatabaseSettings.URL_VARIABLE + " to run against PostgreSQL");
        HikariDataSource pool = settings.orElseThrow().toDataSource();
        return new DemoDatabase(new JdbcExecutor(pool), pool::close);
    }

    JdbcExecutor executor() {
        return executor;
    }

    @Override
    public void close() {
        onClose.run();
    }
}
