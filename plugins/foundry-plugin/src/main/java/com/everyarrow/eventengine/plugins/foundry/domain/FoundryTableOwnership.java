package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

/** Checks the existing surface selections while the caller holds the project transaction lock. */
public final class FoundryTableOwnership {
    private FoundryTableOwnership() { }

    public static void validate(Connection metadata, String project, String customer, int server,
                                String model, String schema, JsonArray selected) throws SQLException {
        validate(metadata, project, customer, server, model, schema, selected, null);
    }

    /** Rechecks persisted selections before generation, excluding only the selected surface itself. */
    public static void validateExisting(Connection metadata, String project, String customer, String surface)
            throws SQLException {
        if (metadata.getAutoCommit()) throw new SQLException("Surface ownership validation requires a transaction.");
        try (var lock = metadata.prepareStatement("""
                SELECT id FROM event_manager.project
                WHERE id=?::uuid AND customer_id=?::uuid AND status='ACTIVE' FOR UPDATE
                """)) {
            lock.setString(1, project);
            lock.setString(2, customer);
            try (var rows = lock.executeQuery()) {
                if (!rows.next()) throw new SQLException("Active owned project not found.");
            }
        }
        try (var query = metadata.prepareStatement("""
                SELECT customer_server_id, model_id::text, schema_name, selected_tables::text
                FROM event_manager.foundry_project_profile
                WHERE project_id=?::uuid AND surface_id=?::uuid
                """)) {
            query.setString(1, project);
            query.setString(2, surface);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new SQLException("API surface not found in project.");
                validate(metadata, project, customer, rows.getInt(1), rows.getString(2), rows.getString(3),
                        JsonParser.parseString(rows.getString(4)).getAsJsonArray(), surface);
            }
        }
    }

    private static void validate(Connection metadata, String project, String customer, int server,
            String model, String schema, JsonArray selected, String excludedSurface) throws SQLException {
        try (var candidate = openConnection(metadata, customer, server, true)) {
            var requested = tables(candidate, model, schema, selected);
            var owned = occupiedTables(metadata, candidate, excludedSurface);
            for (var table : requested) {
                if (owned.contains(table)) throw new SQLException("Table " + table.qualifiedName()
                        + " already belongs to an API surface.", "23505");
            }
        }
    }

    /** Discovery uses the same ownership check without exposing other customers' project names. */
    public static Set<FoundryTableSelection.SelectedTable> occupiedTables(Connection metadata, String customer, int server)
            throws SQLException {
        try (var candidate = openConnection(metadata, customer, server, true)) {
            return occupiedTables(metadata, candidate, null);
        }
    }

    private static Set<FoundryTableSelection.SelectedTable> occupiedTables(Connection metadata, Connection candidate,
            String excludedSurface) throws SQLException {
            var identity = FoundryDatabaseConnections.identify(candidate);
            Set<FoundryTableSelection.SelectedTable> result = new HashSet<>();
            try (var query = metadata.prepareStatement("""
                    SELECT fp.customer_server_id, fp.model_id::text, fp.schema_name,
                           fp.selected_tables::text, cs.verified_database_identity::text
                    FROM event_manager.foundry_project_profile fp
                    JOIN connector.customer_server cs ON cs.id=fp.customer_server_id
                    JOIN event_manager.project p ON p.id=fp.project_id AND p.status='ACTIVE'
                    WHERE fp.customer_server_id IS NOT NULL AND (?::uuid IS NULL OR fp.surface_id <> ?::uuid)
                    ORDER BY fp.surface_id
                    """)) {
                query.setString(1, excludedSurface);
                query.setString(2, excludedSurface);
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        String storedIdentity = rows.getString(5);
                        if (storedIdentity == null) {
                            throw new SQLException("An existing API surface connection needs database identity verification. "
                                    + "Open its source resources before generating another surface.");
                        }
                        JsonObject verified = JsonParser.parseString(storedIdentity).getAsJsonObject();
                        var existingIdentity = new FoundryDatabaseConnections.DatabaseIdentity(
                                verified.get("serverAddress").getAsString(), verified.get("serverPort").getAsInt(),
                                verified.get("database").getAsString());
                        if (!identity.equals(existingIdentity)) continue;
                        // The selected connection reaches the same database; no other credentials are needed.
                        result.addAll(tables(candidate, rows.getString(2), rows.getString(3),
                                JsonParser.parseString(rows.getString(4)).getAsJsonArray()));
                    }
                }
            }
        return result;
    }

    private static Set<FoundryTableSelection.SelectedTable> tables(Connection connection, String model,
            String schema, JsonArray selected) throws SQLException {
        if (model == null) return new HashSet<>(FoundryTableSelection.resolve(connection, schema, selected));
        if (schema == null || schema.isBlank()) throw new SQLException("Model surface has no deployment schema.");
        var result = new HashSet<FoundryTableSelection.SelectedTable>();
        for (var element : selected) {
            String name = element.getAsString();
            if (name.startsWith(schema + ".")) name = name.substring(schema.length() + 1);
            if (!FoundryDataModelMaterializer.isValidIdentifier(name)) throw new SQLException("Invalid model table name.");
            result.add(new FoundryTableSelection.SelectedTable(schema, name));
        }
        return result;
    }

    static Connection openOwnedConnection(Connection metadata, String customer, int server) throws SQLException {
        return openConnection(metadata, customer, server, false);
    }

    private static Connection openConnection(Connection metadata, String customer, int server, boolean verify)
            throws SQLException {
        JsonObject details;
        int supportedServerId;
        try (var query = metadata.prepareStatement("""
                SELECT cs.connection_properties::text, cs.supported_server_id FROM connector.customer_server cs
                JOIN connector.supported_servers ss ON ss.id=cs.supported_server_id
                WHERE cs.id=? AND cs.customer_id=?::uuid AND ss.type='Database'
                """)) {
            query.setInt(1, server);
            query.setString(2, customer);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new SQLException("Owned database connection not found.");
                details = JsonParser.parseString(rows.getString(1)).getAsJsonObject();
                supportedServerId = rows.getInt(2);
            }
        }
        String savedProperties = details.toString();
        ServerHelper.decryptConnectionDetails(details);
        String user = details.has("username") && !details.get("username").isJsonNull()
                ? details.get("username").getAsString() : details.get("user").getAsString();
        Connection selected = FoundryDatabaseConnections.openPostgres(details.get("host").getAsString(), details.get("port").getAsInt(),
                details.get("database").getAsString(), user, details.get("password").getAsString());
        if (!verify) return selected;
        try {
            var identity = FoundryDatabaseConnections.identify(selected);
            JsonObject verified = new JsonObject();
            verified.addProperty("serverAddress", identity.serverAddress());
            verified.addProperty("serverPort", identity.serverPort());
            verified.addProperty("database", identity.database());
            try (var update = metadata.prepareStatement("""
                    UPDATE connector.customer_server SET verified_database_identity=?::jsonb
                    WHERE id=? AND customer_id=?::uuid AND connection_properties=?::jsonb AND supported_server_id=?
                    """)) {
                update.setString(1, verified.toString());
                update.setInt(2, server);
                update.setString(3, customer);
                update.setString(4, savedProperties);
                update.setInt(5, supportedServerId);
                if (update.executeUpdate() != 1) throw new SQLException("Connection changed during verification. Retry the request.");
            }
            return selected;
        } catch (SQLException | RuntimeException failure) {
            try { selected.close(); } catch (SQLException closeFailure) { failure.addSuppressed(closeFailure); }
            throw failure;
        }
    }
}
