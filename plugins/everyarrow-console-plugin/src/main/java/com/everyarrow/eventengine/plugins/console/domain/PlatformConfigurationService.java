package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.boot.ManagedConfigurationBootstrap;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.*;
import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

/** Installation configuration; every entry point uses the canonical scoped security decision. */
public final class PlatformConfigurationService {
    public JsonObject list(SecurityContext actor) throws SQLException {
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            requireAdministrator(connection, actor);
            JsonObject response = new JsonObject();
            response.addProperty("revision", revision(connection, false));
            response.addProperty("loadedRevision", ManagedConfigurationBootstrap.loadedRevision());
            response.addProperty("managedLoadingEnabled", ManagedConfigurationBootstrap.loadedRevision() >= 0);
            JsonArray rows = new JsonArray();
            try (var statement = connection.prepareStatement("""
                    SELECT d.*,v.value,v.revision AS saved_revision FROM event_manager.configuration_definition d
                    LEFT JOIN event_manager.configuration_value v USING(name) ORDER BY d.category,d.label
                    """); var result = statement.executeQuery()) {
                while (result.next()) {
                    JsonObject row = new JsonObject();
                    String name = result.getString("name");
                    boolean secret = result.getBoolean("secret");
                    String target = result.getString("target");
                    row.addProperty("name", name);
                    for (String field : new String[]{"category", "label", "description", "target", "activation", "owner"}) {
                        row.addProperty(field, result.getString(field));
                    }
                    row.addProperty("type", result.getString("value_type"));
                    row.addProperty("editable", result.getBoolean("editable") && !secret);
                    row.addProperty("secret", secret);
                    for (String bound : new String[]{"minimum", "maximum"}) {
                        long value = result.getLong(bound);
                        if (!result.wasNull()) row.addProperty(bound, value);
                    }
                    // Never resolve a secret just to render the grid. Other process values are unknown.
                    row.add("savedValue", secret ? JsonNull.INSTANCE : json(result.getString("value")));
                    String active = !secret && target.contains("event-manager")
                            ? Environment.getInstance().get(name) : null;
                    row.add("activeValue", json(active));
                    row.addProperty("source", ManagedConfigurationBootstrap.loadedValues().containsKey(name)
                            ? "Database startup snapshot" : "Existing owner / startup configuration");
                    boolean hasSavedRevision = result.getObject("saved_revision") != null;
                    row.addProperty("status", secret ? "Managed outside this grid"
                            : !hasSavedRevision ? "Existing source"
                            : !target.contains("event-manager") ? "Activation by owning runtime required"
                            : ManagedConfigurationBootstrap.loadedRevision() < result.getLong("saved_revision")
                            ? "Restart required" : "Loaded by this Event Manager");
                    rows.add(row);
                }
            }
            response.add("rows", rows);
            connection.commit();
            return response;
        }
    }

    public JsonObject save(SecurityContext actor, JsonObject request) throws SQLException {
        if (request == null || !request.has("revision") || !request.get("revision").toString().matches("[0-9]+")) {
            throw new IllegalArgumentException("An exact configuration revision is required");
        }
        JsonArray changes = request.has("changes") && request.get("changes").isJsonArray()
                ? request.getAsJsonArray("changes") : new JsonArray();
        if (changes.isEmpty() || changes.size() > 200) throw new IllegalArgumentException("Provide 1 to 200 changes");
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            connection.setAutoCommit(false);
            try {
                requireAdministrator(connection, actor);
                long previous = revision(connection, true);
                if (previous != request.get("revision").getAsLong()) {
                    throw new IllegalArgumentException("Configuration changed. Reload and review your draft against the latest revision.");
                }
                long next = Math.addExact(previous, 1);
                Set<String> seen = new HashSet<>();
                JsonArray audit = new JsonArray();
                for (JsonElement element : changes) {
                    if (!element.isJsonObject()) throw new IllegalArgumentException("Invalid change");
                    JsonObject change = element.getAsJsonObject();
                    String name = requiredString(change, "name");
                    if (!seen.add(name)) throw new IllegalArgumentException("Duplicate setting: " + name);
                    String value = change.has("value") && change.get("value").isJsonNull() ? null : requiredString(change, "value");
                    try (var query = connection.prepareStatement("""
                            SELECT d.*,v.value FROM event_manager.configuration_definition d
                            LEFT JOIN event_manager.configuration_value v USING(name) WHERE d.name=?
                            """)) {
                        query.setString(1, name);
                        try (var definition = query.executeQuery()) {
                            if (!definition.next() || !definition.getBoolean("editable") || definition.getBoolean("secret")) {
                                throw new IllegalArgumentException("Setting is not editable: " + name);
                            }
                            if (value != null) {
                                validate(value, definition.getString("value_type"),
                                        definition.getObject("minimum", Long.class), definition.getObject("maximum", Long.class));
                                validatePublicConsoleField(name, value);
                            }
                            JsonObject entry = new JsonObject();
                            entry.addProperty("name", name);
                            entry.add("previous", json(definition.getString("value")));
                            entry.add("value", json(value));
                            audit.add(entry);
                        }
                    }
                    // A null override is a durable reset with its own revision, not a lost tombstone.
                    try (var update = connection.prepareStatement("""
                            INSERT INTO event_manager.configuration_value(name,value,revision,updated_by) VALUES(?,?,?,?::uuid)
                            ON CONFLICT(name) DO UPDATE SET value=EXCLUDED.value,revision=EXCLUDED.revision,
                            updated_by=EXCLUDED.updated_by,updated_at=now()
                            """)) {
                        update.setString(1, name); update.setString(2, value); update.setLong(3, next);
                        update.setString(4, actor.getPrincipalId()); update.executeUpdate();
                    }
                }
                try (var update = connection.prepareStatement("UPDATE event_manager.configuration_revision SET revision=? WHERE id=1")) {
                    update.setLong(1, next); update.executeUpdate();
                }
                try (var insert = connection.prepareStatement("INSERT INTO event_manager.configuration_audit(revision,actor_id,changes) VALUES(?,?::uuid,?::jsonb)")) {
                    insert.setLong(1, next); insert.setString(2, actor.getPrincipalId()); insert.setString(3, audit.toString()); insert.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
        return list(actor);
    }

    public JsonObject history(SecurityContext actor) throws SQLException {
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            requireAdministrator(connection, actor);
            JsonArray rows = new JsonArray();
            try (var query = connection.prepareStatement("SELECT revision,actor_id,changes,created_at FROM event_manager.configuration_audit ORDER BY revision DESC LIMIT 50");
                 var result = query.executeQuery()) {
                while (result.next()) {
                    JsonObject row = new JsonObject();
                    row.addProperty("revision", result.getLong(1)); row.addProperty("actor", result.getString(2));
                    row.add("changes", JsonParser.parseString(result.getString(3))); row.addProperty("at", result.getString(4)); rows.add(row);
                }
            }
            JsonObject response = new JsonObject(); response.add("rows", rows); return response;
        }
    }

    static void requireAdministrator(Connection connection, SecurityContext actor) throws SQLException {
        if (actor == null || !actor.isAuthenticated() || actor.getPrincipalId() == null) {
            throw new SecurityAccessDeniedException("Platform administrator access required");
        }
        try (var query = connection.prepareStatement("SELECT app_security.check_platform_configuration_access(?::json)")) {
            JsonObject identity = new JsonObject();
            identity.addProperty("principal_id", actor.getPrincipalId());
            query.setString(1, identity.toString());
            try (var result = query.executeQuery()) {
                if (!result.next()) throw new SecurityAccessDeniedException("Platform administrator access required");
                JsonObject decision = JsonParser.parseString(result.getString(1)).getAsJsonObject();
                if (!decision.has("authorized") || !decision.get("authorized").getAsBoolean()) {
                    throw new SecurityAccessDeniedException("Platform administrator access required");
                }
            }
        }
    }

    private static long revision(Connection connection, boolean lock) throws SQLException {
        try (var query = connection.prepareStatement("SELECT revision FROM event_manager.configuration_revision WHERE id=1" + (lock ? " FOR UPDATE" : ""));
             var result = query.executeQuery()) {
            if (!result.next()) throw new SQLException("Platform configuration migration has not been installed");
            return result.getLong(1);
        }
    }

    private static String requiredString(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isString()) {
            throw new IllegalArgumentException("Expected text for " + key);
        }
        return object.get(key).getAsString();
    }

    private static JsonElement json(String value) { return value == null ? JsonNull.INSTANCE : new JsonPrimitive(value); }

    static void validatePublicConsoleField(String name, String value) {
        if (Set.of("VITE_QUERY_PATH", "VITE_EVENT_PATH", "VITE_FOUNDRY_QUERY_PATH", "VITE_FOUNDRY_EVENT_PATH", "VITE_SOCKET_SERVER_PATH").contains(name)
                && (!value.startsWith("/") || value.startsWith("//") || value.contains("\\") || value.contains("?") || value.contains("#"))) {
            throw new IllegalArgumentException("Console routes must be same-origin paths beginning with a single slash");
        }
        if (name.equals("VITE_EVENT_MANAGER_SURFACE") && !Set.of("everyarrow-public", "everyarrow-internal").contains(value)) {
            throw new IllegalArgumentException("Choose everyarrow-public or everyarrow-internal");
        }
        if (name.equals("VITE_CONSOLE_ID") && !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
            throw new IllegalArgumentException("A Console UUID is required");
        }
    }

    static void validate(String value, String type, Long minimum, Long maximum) {
        if (value.length() > 4096 || value.indexOf('\0') >= 0 || value.contains("\r") || value.contains("\n")) {
            throw new IllegalArgumentException("Value must be a single line of at most 4096 characters");
        }
        switch (type) {
            case "integer" -> {
                if (!value.matches("[0-9]+")) throw new IllegalArgumentException("A whole number is required");
                long number = Long.parseLong(value);
                if ((minimum != null && number < minimum) || (maximum != null && number > maximum)) {
                    throw new IllegalArgumentException("Number is outside the supported range");
                }
            }
            case "boolean" -> {
                if (!Set.of("true", "false").contains(value)) throw new IllegalArgumentException("Choose true or false");
            }
            case "path" -> {
                for (String item : value.split(",", -1)) {
                    String path = item.trim();
                    if (!path.matches("/workspace(?:/.*)?") || path.contains("..") || path.contains("\\")) {
                        throw new IllegalArgumentException("Docker paths must remain under /workspace");
                    }
                }
            }
            case "url", "origins" -> {
                if (value.isEmpty() && type.equals("url")) return; // Same-origin Console endpoint.
                for (String item : type.equals("origins") ? value.split(",", -1) : new String[]{value}) {
                    URI uri = URI.create(item.trim());
                    if (uri.getScheme() == null || !Set.of("http", "https", "ws", "wss").contains(uri.getScheme()) || uri.getHost() == null
                            || uri.getUserInfo() != null || uri.getFragment() != null
                            || (type.equals("origins") && (uri.getQuery() != null || (uri.getPath() != null && !uri.getPath().isEmpty() && !uri.getPath().equals("/"))))) {
                        throw new IllegalArgumentException("Provide a supported URL without credentials; origins cannot include paths");
                    }
                }
            }
            case "text" -> { if (value.isBlank()) throw new IllegalArgumentException("A value is required; reset to use the existing source"); }
            default -> throw new IllegalArgumentException("Unsupported setting type");
        }
    }
}
