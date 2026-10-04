package com.everyarrow.utilities.environment;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads one committed, non-secret configuration snapshot from a caller-owned schema. */
public record JdbcConfigurationSnapshot(long revision, Map<String, String> values) {
    public JdbcConfigurationSnapshot {
        values = Map.copyOf(values);
    }

    public static JdbcConfigurationSnapshot load(Connection connection, String schema, String target)
            throws SQLException {
        if (schema == null || !schema.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid configuration schema");
        }
        Map<String, String> values = new LinkedHashMap<>();
        long revision = 0;
        boolean foundRevision = false;
        // One statement provides a consistent revision and values under READ COMMITTED.
        String sql = "SELECT r.revision, d.name, v.value FROM " + schema + ".configuration_revision r "
                + "LEFT JOIN " + schema + ".configuration_definition d ON ?=ANY(string_to_array(d.target,',')) AND d.editable AND NOT d.secret "
                + "LEFT JOIN " + schema + ".configuration_value v ON v.name = d.name WHERE r.id = 1";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, target);
            try (var result = statement.executeQuery()) {
                while (result.next()) {
                    foundRevision = true;
                    revision = result.getLong(1);
                    if (result.getString(2) != null && result.getString(3) != null) {
                        values.put(result.getString(2), result.getString(3));
                    }
                }
            }
        }
        if (!foundRevision) throw new SQLException("Configuration revision has not been initialized");
        return new JdbcConfigurationSnapshot(revision, values);
    }

    /** Startup only: managed values take precedence over the initial file/process snapshot. */
    public void installEnvironment() {
        values.forEach(Environment::put);
    }
}
