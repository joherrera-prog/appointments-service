package com.appointments.repository.jdbc;

import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;

// Create an isolated in-memory H2 database with the test schema.
final class H2TestDatabase {

    private H2TestDatabase() {
    }

    static JdbcExecutor newExecutor() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1;INIT=RUNSCRIPT FROM 'classpath:db/h2-schema.sql'");
        return new JdbcExecutor(dataSource);
    }
}
