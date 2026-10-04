package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.services.DatabaseConnectionResolver;
import com.everyarrow.utilities.db.ConnectionPool;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.Function;

/** Resolves generated registry bindings from deployment settings or the saved project connection. */
public final class FoundryConnectionResolver implements DatabaseConnectionResolver {
    private final Function<String, String> configuration;

    public FoundryConnectionResolver(Function<String, String> configuration) {
        this.configuration = configuration;
    }

    public static String reference(String projectId, int serverId) {
        if (serverId <= 0) throw new IllegalArgumentException("Connection id must be positive");
        return "foundry:" + UUID.fromString(projectId) + ":" + serverId;
    }

    public static String environmentPrefix(String reference) {
        String[] parts = parse(reference);
        return "FOUNDRY_" + parts[1].replace("-", "").toUpperCase(java.util.Locale.ROOT)
                + "_CONNECTION_" + parts[2] + "_";
    }

    @Override
    public Connection open(String reference, String expectedDatabase) throws SQLException {
        String[] parts = parse(reference);
        String prefix = environmentPrefix(reference);
        // Explicit deployment settings allow the exported project plugin to run without Console metadata.
        boolean deployed = java.util.stream.Stream.of("HOST", "PORT", "DATABASE", "USERNAME", "PASSWORD")
                .anyMatch(key -> configuration.apply(prefix + key) != null);
        if (deployed) {
            String database = required(prefix, "DATABASE");
            requireDatabase(database, expectedDatabase);
            int port;
            try { port = Integer.parseInt(required(prefix, "PORT")); }
            catch (NumberFormatException failure) { throw new SQLException("Invalid deployment database port", failure); }
            return FoundryDatabaseConnections.openPostgres(required(prefix, "HOST"), port, database,
                    required(prefix, "USERNAME"), required(prefix, "PASSWORD"));
        }
        try (Connection metadata = ConnectionPool.getPostgresConnection();
             var query = metadata.prepareStatement("""
                     SELECT p.customer_id::text
                     FROM event_manager.project p
                     WHERE p.id=?::uuid AND p.status='ACTIVE'
                       AND EXISTS (SELECT 1 FROM event_manager.foundry_project_profile fp
                                   WHERE fp.project_id=p.id AND fp.customer_server_id=?)
                     """)) {
            query.setString(1, parts[1]);
            query.setInt(2, Integer.parseInt(parts[2]));
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new SQLException("Active Foundry project connection is unavailable");
                Connection selected = FoundryTableOwnership.openOwnedConnection(metadata, rows.getString(1),
                        Integer.parseInt(parts[2]));
                try {
                    requireDatabase(selected.getCatalog(), expectedDatabase);
                    return selected;
                } catch (SQLException failure) {
                    try { selected.close(); } catch (SQLException closeFailure) { failure.addSuppressed(closeFailure); }
                    throw failure;
                }
            }
        }
    }

    private static void requireDatabase(String actual, String expected) throws SQLException {
        if (expected == null || !expected.equals(actual)) {
            throw new SQLException("Bound database no longer matches the generated registry; regenerate the API");
        }
    }

    private String required(String prefix, String name) throws SQLException {
        String value = configuration.apply(prefix + name);
        if (value == null || value.isBlank()) throw new SQLException("Missing deployment connection setting: " + prefix + name);
        return value;
    }

    private static String[] parse(String reference) {
        String[] parts = reference == null ? new String[0] : reference.split(":", -1);
        if (parts.length != 3 || !"foundry".equals(parts[0])
                || !reference(parts[1], Integer.parseInt(parts[2])).equals(reference)) {
            throw new IllegalArgumentException("Invalid Foundry connection reference");
        }
        return parts;
    }
}
