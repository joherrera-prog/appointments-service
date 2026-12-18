package com.appointments.repository.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;

// Convert the current row of a ResultSet into one object.
@FunctionalInterface
public interface RowMapper<T> {

    T map(ResultSet resultSet) throws SQLException;
}
