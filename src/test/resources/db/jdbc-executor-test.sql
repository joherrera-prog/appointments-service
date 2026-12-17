-- H2 schema for JdbcExecutorTest; mirrors the clients table in db/schema.sql.
CREATE TABLE IF NOT EXISTS clients (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    email VARCHAR(254) NOT NULL
);
