package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Validates and atomically imports versioned connection manifests.
 *
 * <p>The service deliberately returns only connection identity and action
 * metadata. Connection properties, including protected values, never cross
 * the response boundary.</p>
 */
public final class ConnectionManifestService {
    private static final String DATABASE = "EveryArrow";
    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_CONNECTIONS = 100;

    public JsonObject validate(ServiceCall serviceCall) throws SQLException {
        return execute(serviceCall, false);
    }

    public JsonObject importManifest(ServiceCall serviceCall) throws SQLException {
        return execute(serviceCall, true);
    }

    private JsonObject execute(ServiceCall serviceCall, boolean apply) throws SQLException {
        JsonObject params = serviceCall.getParams();
        String customerId = requiredString(params, "customer_id");
        String projectId = requiredString(params, "project_id");
        JsonObject manifest = requiredObject(params, "manifest");
        String correlationId = UUID.randomUUID().toString();

        try (Connection connection = ConnectionPool.getPostgresConnection(DATABASE)) {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                requireActiveProject(connection, customerId, projectId);
                ManifestPlan plan = buildPlan(connection, customerId, projectId, manifest);
                if (!plan.errors().isEmpty()) {
                    connection.rollback();
                    return result(correlationId, apply, false, plan.entries(), plan.errors());
                }

                if (apply) {
                    applyPlan(connection, customerId, projectId, params, plan.entries());
                    connection.commit();
                } else {
                    connection.rollback();
                }
                return result(correlationId, apply, true, plan.entries(), List.of());
            } catch (RuntimeException | SQLException failure) {
                connection.rollback();
                throw failure;
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }

    private ManifestPlan buildPlan(
            Connection connection,
            String customerId,
            String projectId,
            JsonObject manifest) throws SQLException {
        List<String> errors = new ArrayList<>();
        List<PlanEntry> entries = new ArrayList<>();

        if (!manifest.has("schemaVersion")
                || !manifest.get("schemaVersion").isJsonPrimitive()
                || manifest.get("schemaVersion").getAsInt() != SCHEMA_VERSION) {
            errors.add("schemaVersion must be 1.");
            return new ManifestPlan(entries, errors);
        }
        if (!manifest.has("connections") || !manifest.get("connections").isJsonArray()) {
            errors.add("connections must be an array.");
            return new ManifestPlan(entries, errors);
        }

        JsonArray connectionRecords = manifest.getAsJsonArray("connections");
        if (connectionRecords.isEmpty()) {
            errors.add("connections must contain at least one record.");
        }
        if (connectionRecords.size() > MAX_CONNECTIONS) {
            errors.add("connections may contain at most " + MAX_CONNECTIONS + " records.");
        }
        if (!errors.isEmpty()) {
            return new ManifestPlan(entries, errors);
        }

        Map<String, ServerDefinition> servers = loadServerDefinitions(connection);
        Map<String, List<ExistingConnection>> existing = loadExistingConnections(connection, customerId);
        Set<String> manifestNames = new HashSet<>();

        for (int index = 0; index < connectionRecords.size(); index++) {
            JsonElement element = connectionRecords.get(index);
            String path = "connections[" + index + "]";
            if (!element.isJsonObject()) {
                errors.add(path + " must be an object.");
                continue;
            }
            JsonObject record = element.getAsJsonObject();
            String name = optionalTrimmedString(record, "name");
            String serverType = optionalTrimmedString(record, "serverType");
            if (name == null) {
                errors.add(path + ".name is required.");
                continue;
            }
            String normalizedName = normalize(name);
            if (!manifestNames.add(normalizedName)) {
                errors.add(path + ".name duplicates another manifest connection.");
                continue;
            }
            if (serverType == null) {
                errors.add(path + ".serverType is required.");
                continue;
            }
            ServerDefinition server = servers.get(normalize(serverType));
            if (server == null) {
                errors.add(path + ".serverType is not registered: " + serverType);
                continue;
            }
            if (!record.has("connectionDetails") || !record.get("connectionDetails").isJsonObject()) {
                errors.add(path + ".connectionDetails must be an object.");
                continue;
            }

            List<ExistingConnection> matches = existing.getOrDefault(normalizedName, List.of());
            if (matches.size() > 1) {
                errors.add(path + ".name matches multiple existing connections.");
                continue;
            }
            ExistingConnection current = matches.isEmpty() ? null : matches.get(0);
            if (current != null && current.supportedServerId() != server.id()) {
                errors.add(path + ".name conflicts with a different serverType.");
                entries.add(new PlanEntry(
                        name, server.name(), server.id(), "conflict", current.id(),
                        new JsonObject()));
                continue;
            }

            JsonObject desired = current == null
                    ? new JsonObject()
                    : decryptedCopy(current.properties());
            addDefaults(desired, server);
            int errorsBefore = errors.size();
            mergeManifestProperties(
                    desired,
                    record.getAsJsonObject("connectionDetails"),
                    server,
                    path,
                    errors);
            validateRequiredProperties(desired, server, path, errors);
            if (errors.size() > errorsBefore) {
                continue;
            }

            String action;
            Integer connectionId = current == null ? null : current.id();
            if (current == null) {
                action = "create";
            } else if (sameRegisteredProperties(decryptedCopy(current.properties()), desired, server)) {
                action = "unchanged";
            } else {
                action = "update";
            }
            entries.add(new PlanEntry(
                    name, server.name(), server.id(), action, connectionId,
                    desired));
        }
        return new ManifestPlan(entries, errors);
    }

    private void applyPlan(
            Connection connection,
            String customerId,
            String projectId,
            JsonObject requestParams,
            List<PlanEntry> entries) throws SQLException {
        for (PlanEntry entry : entries) {
            int connectionId = entry.connectionId() == null ? -1 : entry.connectionId();
            if (!"unchanged".equals(entry.action())) {
                JsonObject encryptedProperties = entry.properties().deepCopy();
                if ("create".equals(entry.action())) {
                    ServerHelper.encryptConnectionProperties(entry.supportedServerId(), encryptedProperties);
                } else {
                    ServerHelper.encryptUpdatedConnectionProperties(connection, customerId, connectionId,
                            entry.supportedServerId(), encryptedProperties);
                }
                JsonObject operation = new JsonObject();
                operation.addProperty("customer_id", customerId);
                operation.addProperty("name", entry.name());
                operation.addProperty("supported_server_id", entry.supportedServerId());
                operation.add("connection_properties", encryptedProperties);
                if ("create".equals(entry.action())) {
                    JsonObject created = callFunction(
                            connection, "connector", "create_customer_server", operation);
                    connectionId = requiredSuccessfulId(created, "Connection creation failed");
                } else {
                    operation.addProperty("id", connectionId);
                    JsonObject updated = callFunction(
                            connection, "connector", "update_customer_server", operation);
                    requireSuccess(updated, "Connection update failed");
                }
            }

            entry.setConnectionId(connectionId);
        }
    }

    private static Map<String, ServerDefinition> loadServerDefinitions(Connection connection)
            throws SQLException {
        Map<Integer, ServerDefinitionBuilder> builders = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT ss.id, ss.name, ss.type,
                       sp.property_key, sp.default_value,
                       COALESCE(sp.is_required, false), COALESCE(sp.is_protected, false)
                FROM connector.supported_servers ss
                LEFT JOIN connector.supported_server_properties sp
                  ON sp.supported_server_id = ss.id
                WHERE COALESCE(ss.show_in_console, false)
                ORDER BY ss.id, sp.order_id, sp.id
                """); ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                int id = rows.getInt(1);
                ServerDefinitionBuilder builder = builders.computeIfAbsent(
                        id,
                        ignored -> new ServerDefinitionBuilder(id, rowsUnchecked(rows, 2), rowsUnchecked(rows, 3)));
                String key = rows.getString(4);
                if (key != null && !key.isBlank()) {
                    builder.properties.put(key, new PropertyDefinition(
                            key,
                            rows.getString(5),
                            rows.getBoolean(6),
                            rows.getBoolean(7)));
                }
            }
        }
        Map<String, ServerDefinition> result = new HashMap<>();
        for (ServerDefinitionBuilder builder : builders.values()) {
            ServerDefinition definition = builder.build();
            result.put(normalize(definition.name()), definition);
        }
        return result;
    }

    private static Map<String, List<ExistingConnection>> loadExistingConnections(
            Connection connection,
            String customerId) throws SQLException {
        Map<String, List<ExistingConnection>> result = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT id, name, supported_server_id, connection_properties
                FROM connector.customer_server
                WHERE customer_id = ?::uuid
                ORDER BY id
                """)) {
            statement.setString(1, customerId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    JsonObject properties = parseObject(rows.getString(4));
                    ExistingConnection existing = new ExistingConnection(
                            rows.getInt(1), rows.getString(2), rows.getInt(3), properties);
                    result.computeIfAbsent(normalize(existing.name()), ignored -> new ArrayList<>())
                            .add(existing);
                }
            }
        }
        return result;
    }

    private static void requireActiveProject(
            Connection connection,
            String customerId,
            String projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT 1
                FROM event_manager.project
                WHERE id = ?::uuid AND customer_id = ?::uuid AND status = 'ACTIVE'
                """)) {
            statement.setString(1, projectId);
            statement.setString(2, customerId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new ServiceCallHandlerException(
                            "Active project not found in authenticated customer scope");
                }
            }
        }
    }

    private static void addDefaults(JsonObject properties, ServerDefinition server) {
        for (PropertyDefinition property : server.properties().values()) {
            if (!properties.has(property.key())
                    && property.defaultValue() != null
                    && !property.defaultValue().isBlank()) {
                properties.addProperty(property.key(), property.defaultValue());
            }
        }
    }

    private static void mergeManifestProperties(
            JsonObject desired,
            JsonObject supplied,
            ServerDefinition server,
            String path,
            List<String> errors) {
        for (Map.Entry<String, JsonElement> entry : supplied.entrySet()) {
            PropertyDefinition property = server.properties().get(entry.getKey());
            if (property == null) {
                errors.add(path + ".connectionDetails." + entry.getKey()
                        + " is not registered for " + server.name() + ".");
                continue;
            }
            String value = resolveValue(
                    entry.getValue(),
                    property,
                    path + ".connectionDetails." + entry.getKey(),
                    errors);
            if (value != null) {
                desired.addProperty(entry.getKey(), value);
            }
        }
    }

    private static String resolveValue(
            JsonElement value,
            PropertyDefinition property,
            String path,
            List<String> errors) {
        if (value == null || value.isJsonNull()) {
            errors.add(path + " cannot be null.");
            return null;
        }
        if (value.isJsonPrimitive()) {
            if (property.protectedValue()) {
                errors.add(path + " is protected and must use an {$env: NAME} reference.");
                return null;
            }
            String normalized = value.getAsString().trim();
            if (normalized.isEmpty()) {
                errors.add(path + " cannot be blank.");
                return null;
            }
            return normalized;
        }
        if (value.isJsonObject()) {
            JsonObject reference = value.getAsJsonObject();
            if (reference.size() == 1
                    && reference.has("$env")
                    && reference.get("$env").isJsonPrimitive()) {
                String key = reference.get("$env").getAsString().trim();
                if (key.isEmpty()) {
                    errors.add(path + ".$env cannot be blank.");
                    return null;
                }
                String resolved = Environment.getInstance().get(key);
                if (resolved == null || resolved.isBlank()) {
                    errors.add(path + " references an unavailable environment value.");
                    return null;
                }
                return resolved;
            }
        }
        errors.add(path + " must be a scalar or an {$env: NAME} reference.");
        return null;
    }

    private static void validateRequiredProperties(
            JsonObject desired,
            ServerDefinition server,
            String path,
            List<String> errors) {
        for (PropertyDefinition property : server.properties().values()) {
            if (property.required()
                    && (!desired.has(property.key())
                    || desired.get(property.key()).isJsonNull()
                    || desired.get(property.key()).getAsString().isBlank())) {
                errors.add(path + ".connectionDetails." + property.key() + " is required.");
            }
        }
    }

    private static boolean sameRegisteredProperties(
            JsonObject existing,
            JsonObject desired,
            ServerDefinition server) {
        for (String key : server.properties().keySet()) {
            if (!stringValue(existing, key).equals(stringValue(desired, key))) {
                return false;
            }
        }
        return true;
    }

    private static String stringValue(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsString()
                : "";
    }

    private static JsonObject decryptedCopy(JsonObject properties) {
        JsonObject copy = properties.deepCopy();
        ServerHelper.decryptConnectionDetails(copy);
        return copy;
    }

    private static JsonObject callFunction(
            Connection connection,
            String schema,
            String function,
            JsonObject params) throws SQLException {
        String sql = "SELECT " + schema + "." + function + "(?::json)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, params.toString());
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new ServiceCallHandlerException(function + " returned no result");
                }
                return parseObject(result.getString(1));
            }
        }
    }

    private static int requiredSuccessfulId(JsonObject result, String fallback) {
        requireSuccess(result, fallback);
        if (!result.has("id") || result.get("id").isJsonNull()) {
            throw new ServiceCallHandlerException(fallback + ": missing connection id");
        }
        return result.get("id").getAsInt();
    }

    private static void requireSuccess(JsonObject result, String fallback) {
        if (!result.has("status") || !"success".equalsIgnoreCase(result.get("status").getAsString())) {
            throw new ServiceCallHandlerException(
                    result.has("message") ? result.get("message").getAsString() : fallback);
        }
    }

    private static JsonObject result(
            String correlationId,
            boolean applied,
            boolean valid,
            List<PlanEntry> entries,
            List<String> errors) {
        JsonObject result = new JsonObject();
        // A rejected manifest is a handled validation result, not a transport
        // failure. Keeping the envelope successful lets Event Manager return
        // the validation details instead of converting them to HTTP 500.
        result.addProperty("status", "success");
        result.addProperty("valid", valid);
        result.addProperty("applied", applied && valid);
        result.addProperty("correlationId", correlationId);
        JsonArray records = new JsonArray();
        for (PlanEntry entry : entries) {
            JsonObject record = new JsonObject();
            record.addProperty("name", entry.name());
            record.addProperty("serverType", entry.serverType());
            record.addProperty("action", entry.action());
            if (entry.connectionId() != null) {
                record.addProperty("connectionId", entry.connectionId());
            }
            records.add(record);
        }
        result.add("connections", records);
        JsonArray diagnostics = new JsonArray();
        errors.forEach(diagnostics::add);
        result.add("errors", diagnostics);
        return result;
    }

    private static JsonObject parseObject(String value) {
        if (value == null || value.isBlank()) {
            return new JsonObject();
        }
        JsonElement parsed = JsonParser.parseString(value);
        return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
    }

    private static String requiredString(JsonObject params, String name) {
        String value = optionalTrimmedString(params, name);
        if (value == null) {
            throw new IllegalArgumentException("Missing required parameter: " + name);
        }
        return value;
    }

    private static JsonObject requiredObject(JsonObject params, String name) {
        if (!params.has(name) || !params.get(name).isJsonObject()) {
            throw new IllegalArgumentException(name + " must be a JSON object");
        }
        return params.getAsJsonObject(name);
    }

    private static String optionalTrimmedString(JsonObject object, String name) {
        if (!object.has(name) || object.get(name).isJsonNull() || !object.get(name).isJsonPrimitive()) {
            return null;
        }
        String value = object.get(name).getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static String rowsUnchecked(ResultSet rows, int column) {
        try {
            return rows.getString(column);
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private record ManifestPlan(List<PlanEntry> entries, List<String> errors) {
    }

    private static final class PlanEntry {
        private final String name;
        private final String serverType;
        private final int supportedServerId;
        private final String action;
        private Integer connectionId;
        private final JsonObject properties;

        private PlanEntry(
                String name,
                String serverType,
                int supportedServerId,
                String action,
                Integer connectionId,
                JsonObject properties) {
            this.name = name;
            this.serverType = serverType;
            this.supportedServerId = supportedServerId;
            this.action = action;
            this.connectionId = connectionId;
            this.properties = properties;
        }

        String name() { return name; }
        String serverType() { return serverType; }
        int supportedServerId() { return supportedServerId; }
        String action() { return action; }
        Integer connectionId() { return connectionId; }
        JsonObject properties() { return properties; }
        void setConnectionId(int value) { connectionId = value; }
    }

    private record ExistingConnection(
            int id,
            String name,
            int supportedServerId,
            JsonObject properties) {
    }

    private record PropertyDefinition(
            String key,
            String defaultValue,
            boolean required,
            boolean protectedValue) {
    }

    private record ServerDefinition(
            int id,
            String name,
            String type,
            Map<String, PropertyDefinition> properties) {
    }

    private static final class ServerDefinitionBuilder {
        private final int id;
        private final String name;
        private final String type;
        private final Map<String, PropertyDefinition> properties = new LinkedHashMap<>();

        private ServerDefinitionBuilder(int id, String name, String type) {
            this.id = id;
            this.name = name;
            this.type = type;
        }

        private ServerDefinition build() {
            return new ServerDefinition(id, name, type, Map.copyOf(properties));
        }
    }
}
