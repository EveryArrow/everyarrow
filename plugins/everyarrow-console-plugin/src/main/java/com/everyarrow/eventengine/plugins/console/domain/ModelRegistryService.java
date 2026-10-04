package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import static com.everyarrow.utilities.json.JsonUtils.existsAndNotNull;

public class ModelRegistryService {
    private static final Logger logger = LoggerFactory.getLogger(ModelRegistryService.class);

    public ModelRegistryService(Engine engine) {
    }

    public JsonArray getModels(ServiceCall serviceCall) throws Exception {
        String customerId = requireString(serviceCall, "customer_id");

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT
                         m.id,
                         m.name,
                         m.description,
                         m.customer_server_id,
                         m.dialect,
                         m.validation_status,
                         m.validation_error,
                         m.validated_at,
                         m.created_at,
                         m.updated_at,
                         mv.ddl_text,
                         mv.field_metadata::text AS field_metadata,
                         mv.model_definition::text AS model_definition
                     FROM event_manager.model m
                     LEFT JOIN LATERAL (
                         SELECT
                             model_id,
                             ddl_text,
                             field_metadata,
                             model_definition,
                             version_number,
                             updated_at
                         FROM event_manager.model_version
                         WHERE model_id = m.id
                           AND COALESCE(is_active_row, true) = true
                         ORDER BY version_number DESC, updated_at DESC NULLS LAST, id DESC
                         LIMIT 1
                     ) mv ON true
                     WHERE m.customer_id = ?::uuid
                       AND COALESCE(m.is_active_row, true) = true
                     ORDER BY m.updated_at DESC NULLS LAST, m.created_at DESC NULLS LAST, m.id DESC
                     """)) {
            ps.setString(1, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                JsonArray models = new JsonArray();
                while (rs.next()) {
                    models.add(modelRow(rs, false));
                }
                return models;
            }
        }
    }

    public JsonObject getModel(ServiceCall serviceCall) throws Exception {
        String customerId = requireString(serviceCall, "customer_id");
        String modelId = requireString(serviceCall, "id");

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT
                         m.id,
                         m.name,
                         m.description,
                         m.customer_server_id,
                         m.dialect,
                         m.validation_status,
                         m.validation_error,
                         m.validated_at,
                         m.created_at,
                         m.updated_at,
                         mv.ddl_text,
                         mv.field_metadata::text AS field_metadata,
                         mv.model_definition::text AS model_definition
                     FROM event_manager.model m
                     LEFT JOIN LATERAL (
                         SELECT
                             model_id,
                             ddl_text,
                             field_metadata,
                             model_definition,
                             version_number,
                             updated_at
                         FROM event_manager.model_version
                         WHERE model_id = m.id
                           AND COALESCE(is_active_row, true) = true
                         ORDER BY version_number DESC, updated_at DESC NULLS LAST, id DESC
                         LIMIT 1
                     ) mv ON true
                     WHERE m.customer_id = ?::uuid
                       AND m.id = ?::uuid
                       AND COALESCE(m.is_active_row, true) = true
                     """)) {
            ps.setString(1, customerId);
            ps.setString(2, modelId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("Model not found.");
                }
                return modelRow(rs, true);
            }
        }
    }

    public JsonObject createModel(ServiceCall serviceCall) throws Exception {
        JsonObject params = serviceCall.getParams();
        String customerId = requireString(serviceCall, "customer_id");
        String name = requireString(serviceCall, "name");
        String dialect = normalizeDialect(requireString(serviceCall, "dialect"));
        String ddlText = optionalString(serviceCall, "ddl_text");
        String description = optionalString(serviceCall, "description");
        Integer customerServerId = optionalInteger(serviceCall, "customer_server_id");
        JsonArray fieldMetadata = requireJsonArray(params, "field_metadata");
        JsonObject modelDefinition = requireJsonObject(params, "model_definition").deepCopy();
        String validationStatus = normalizeValidationStatus(optionalString(serviceCall, "validation_status"));
        String validationError = optionalString(serviceCall, "validation_error");

        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            conn.setAutoCommit(false);
            try {
                String modelId;
                Timestamp createdAt;
                Timestamp updatedAt;
                try (PreparedStatement modelPs = conn.prepareStatement("""
                        INSERT INTO event_manager.model (
                            customer_id,
                            customer_server_id,
                            name,
                            description,
                            dialect,
                            validation_status,
                            validation_error,
                            validated_at
                        )
                        VALUES (?::uuid, ?, ?, ?, ?, ?, ?, ?)
                        RETURNING id, created_at, updated_at
                        """)) {
                    modelPs.setString(1, customerId);
                    nullableSetInteger(modelPs, 2, customerServerId);
                    modelPs.setString(3, name.trim());
                    nullableSetString(modelPs, 4, description);
                    modelPs.setString(5, dialect);
                    modelPs.setString(6, validationStatus);
                    nullableSetString(modelPs, 7, validationError);
                    modelPs.setTimestamp(8, isValidated(validationStatus) ? Timestamp.from(Instant.now()) : null);
                    try (ResultSet rs = modelPs.executeQuery()) {
                        if (!rs.next()) {
                            throw new IllegalStateException("Failed to create model.");
                        }
                        modelId = rs.getString("id");
                        createdAt = rs.getTimestamp("created_at");
                        updatedAt = rs.getTimestamp("updated_at");
                    }
                }

                try (PreparedStatement versionPs = conn.prepareStatement("""
                        INSERT INTO event_manager.model_version (
                            model_id,
                            version_number,
                            ddl_text,
                            field_metadata,
                            model_definition
                        )
                        VALUES (?::uuid, 1, ?, ?::jsonb, ?::jsonb)
                        """)) {
                    versionPs.setString(1, modelId);
                    versionPs.setString(2, normalizeDdl(ddlText));
                    versionPs.setString(3, fieldMetadata.toString());
                    versionPs.setString(4, modelDefinition.toString());
                    versionPs.executeUpdate();
                }

                conn.commit();
                JsonObject result = new JsonObject();
                result.addProperty("id", modelId);
                if (createdAt != null) {
                    result.addProperty("created_at", createdAt.toInstant().toString());
                }
                if (updatedAt != null) {
                    result.addProperty("updated_at", updatedAt.toInstant().toString());
                }
                return result;
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    public JsonObject updateModel(ServiceCall serviceCall) throws Exception {
        JsonObject params = serviceCall.getParams();
        String customerId = requireString(serviceCall, "customer_id");
        String modelId = requireString(serviceCall, "id");
        String name = requireString(serviceCall, "name");
        String dialect = normalizeDialect(requireString(serviceCall, "dialect"));
        String ddlText = optionalString(serviceCall, "ddl_text");
        String description = optionalString(serviceCall, "description");
        Integer customerServerId = optionalInteger(serviceCall, "customer_server_id");
        JsonArray fieldMetadata = requireJsonArray(params, "field_metadata");
        JsonObject modelDefinition = requireJsonObject(params, "model_definition").deepCopy();
        String validationStatus = normalizeValidationStatus(optionalString(serviceCall, "validation_status"));
        String validationError = optionalString(serviceCall, "validation_error");

        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement updateModelPs = conn.prepareStatement("""
                        UPDATE event_manager.model
                           SET name = ?,
                               description = ?,
                               customer_server_id = ?,
                               dialect = ?,
                               validation_status = ?,
                               validation_error = ?,
                               validated_at = ?,
                               updated_at = now()
                         WHERE customer_id = ?::uuid
                           AND id = ?::uuid
                           AND COALESCE(is_active_row, true) = true
                        RETURNING updated_at
                        """)) {
                    updateModelPs.setString(1, name.trim());
                    nullableSetString(updateModelPs, 2, description);
                    nullableSetInteger(updateModelPs, 3, customerServerId);
                    updateModelPs.setString(4, dialect);
                    updateModelPs.setString(5, validationStatus);
                    nullableSetString(updateModelPs, 6, validationError);
                    updateModelPs.setTimestamp(7, isValidated(validationStatus) ? Timestamp.from(Instant.now()) : null);
                    updateModelPs.setString(8, customerId);
                    updateModelPs.setString(9, modelId);
                    try (ResultSet rs = updateModelPs.executeQuery()) {
                        if (!rs.next()) {
                            throw new IllegalArgumentException("Model not found.");
                        }
                    }
                }

                int nextVersion = 1;
                try (PreparedStatement versionNumberPs = conn.prepareStatement("""
                        SELECT COALESCE(MAX(version_number), 0) + 1
                        FROM event_manager.model_version
                        WHERE model_id = ?::uuid
                        """)) {
                    versionNumberPs.setString(1, modelId);
                    try (ResultSet rs = versionNumberPs.executeQuery()) {
                        if (rs.next()) {
                            nextVersion = rs.getInt(1);
                        }
                    }
                }

                try (PreparedStatement versionPs = conn.prepareStatement("""
                        INSERT INTO event_manager.model_version (
                            model_id,
                            version_number,
                            ddl_text,
                            field_metadata,
                            model_definition
                        )
                        VALUES (?::uuid, ?, ?, ?::jsonb, ?::jsonb)
                        """)) {
                    versionPs.setString(1, modelId);
                    versionPs.setInt(2, nextVersion);
                    versionPs.setString(3, normalizeDdl(ddlText));
                    versionPs.setString(4, fieldMetadata.toString());
                    versionPs.setString(5, modelDefinition.toString());
                    versionPs.executeUpdate();
                }

                Timestamp updatedAt = null;
                try (PreparedStatement readPs = conn.prepareStatement("""
                        SELECT updated_at
                        FROM event_manager.model
                        WHERE id = ?::uuid
                        """)) {
                    readPs.setString(1, modelId);
                    try (ResultSet rs = readPs.executeQuery()) {
                        if (rs.next()) {
                            updatedAt = rs.getTimestamp("updated_at");
                        }
                    }
                }

                conn.commit();
                JsonObject result = new JsonObject();
                result.addProperty("id", modelId);
                if (updatedAt != null) {
                    result.addProperty("updated_at", updatedAt.toInstant().toString());
                }
                return result;
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    public JsonObject deleteModel(ServiceCall serviceCall) throws Exception {
        String customerId = requireString(serviceCall, "customer_id");
        String modelId = requireString(serviceCall, "id");

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     DELETE FROM event_manager.model
                     WHERE customer_id = ?::uuid
                       AND id = ?::uuid
                     """)) {
            ps.setString(1, customerId);
            ps.setString(2, modelId);
            int deleted = ps.executeUpdate();
            JsonObject result = new JsonObject();
            result.addProperty("deleted", deleted > 0);
            return result;
        }
    }

    public JsonObject validateModelDdl(ServiceCall serviceCall) {
        String dialect = normalizeDialect(requireString(serviceCall, "dialect"));
        String ddlText = normalizeDdl(requireString(serviceCall, "ddl_text"));
        DataModelDdlParser.ParseResult parseResult = DataModelDdlParser.parse(dialect, ddlText);

        JsonObject result = new JsonObject();
        result.addProperty("success", parseResult.valid());
        result.addProperty("validation_status", parseResult.valid() ? "valid" : "invalid");
        if (parseResult.valid()) {
            result.addProperty("validated_at", Instant.now().toString());
        } else {
            result.addProperty("validation_error", String.join(" ", parseResult.errors()));
        }
        result.add("field_metadata", parseResult.fieldMetadata());
        result.add("model_definition", parseResult.modelDefinition());
        JsonArray errors = new JsonArray();
        parseResult.errors().forEach(errors::add);
        result.add("errors", errors);
        return result;
    }

    public JsonObject validateModelSql(ServiceCall serviceCall) {
        return validateModelDdl(serviceCall);
    }

    private JsonObject modelRow(ResultSet rs, boolean includeDdlText) throws Exception {
        JsonObject row = new JsonObject();
        row.addProperty("id", rs.getString("id"));
        row.addProperty("name", rs.getString("name"));
        if (rs.getString("description") != null) {
            row.addProperty("description", rs.getString("description"));
        } else {
            row.add("description", null);
        }
        row.addProperty("dialect", rs.getString("dialect"));
        if (rs.getObject("customer_server_id") != null) {
            row.addProperty("customer_server_id", rs.getInt("customer_server_id"));
        } else {
            row.add("customer_server_id", null);
        }
        if (includeDdlText) {
            String ddlText = rs.getString("ddl_text");
            if (ddlText != null) {
                row.addProperty("ddl_text", ddlText);
            } else {
                row.add("ddl_text", null);
            }
        }
        row.addProperty("validation_status", rs.getString("validation_status"));
        if (rs.getString("validation_error") != null) {
            row.addProperty("validation_error", rs.getString("validation_error"));
        } else {
            row.add("validation_error", null);
        }
        row.add("field_metadata", parseJsonArray(rs.getString("field_metadata")));
        row.add("model_definition", parseJsonObject(rs.getString("model_definition")));
        row.addProperty("model_kind", extractModelKind(row.getAsJsonObject("model_definition")));
        row.addProperty("table_count", extractTableCount(row.getAsJsonObject("model_definition")));
        row.addProperty("relationship_count", extractRelationshipCount(row.getAsJsonObject("model_definition")));
        nullableTimestamp(row, "validated_at", rs.getTimestamp("validated_at"));
        nullableTimestamp(row, "created_at", rs.getTimestamp("created_at"));
        nullableTimestamp(row, "updated_at", rs.getTimestamp("updated_at"));
        return row;
    }

    private int extractTableCount(JsonObject modelDefinition) {
        if (modelDefinition == null) {
            return 0;
        }
        if (modelDefinition.has("tables") && modelDefinition.get("tables").isJsonArray()) {
            return modelDefinition.getAsJsonArray("tables").size();
        }
        JsonArray resources = extractResources(modelDefinition);
        return resources == null ? 0 : resources.size();
    }

    private int extractRelationshipCount(JsonObject modelDefinition) {
        if (modelDefinition == null) {
            return 0;
        }
        JsonArray resourceRelationships = extractResourceRelationships(modelDefinition);
        if (resourceRelationships != null) {
            return resourceRelationships.size();
        }
        if (!modelDefinition.has("tables") || !modelDefinition.get("tables").isJsonArray()) {
            return 0;
        }
        int total = 0;
        for (JsonElement element : modelDefinition.getAsJsonArray("tables")) {
            if (element != null && element.isJsonObject()) {
                JsonObject table = element.getAsJsonObject();
                if (table.has("foreign_keys") && table.get("foreign_keys").isJsonArray()) {
                    total += table.getAsJsonArray("foreign_keys").size();
                }
            }
        }
        return total;
    }

    private String extractModelKind(JsonObject modelDefinition) {
        if (modelDefinition == null) {
            return "ddl";
        }
        if (modelDefinition.has("model_kind") && !modelDefinition.get("model_kind").isJsonNull()) {
            return modelDefinition.get("model_kind").getAsString();
        }
        return extractResources(modelDefinition) != null ? "dittoe_resource" : "ddl";
    }

    private JsonArray extractResources(JsonObject modelDefinition) {
        if (modelDefinition == null) {
            return null;
        }
        if (modelDefinition.has("resource_graph")
                && modelDefinition.get("resource_graph").isJsonObject()) {
            JsonObject resourceGraph = modelDefinition.getAsJsonObject("resource_graph");
            if (resourceGraph.has("resources") && resourceGraph.get("resources").isJsonArray()) {
                return resourceGraph.getAsJsonArray("resources");
            }
        }
        if (modelDefinition.has("resources") && modelDefinition.get("resources").isJsonArray()) {
            return modelDefinition.getAsJsonArray("resources");
        }
        return null;
    }

    private JsonArray extractResourceRelationships(JsonObject modelDefinition) {
        if (modelDefinition == null) {
            return null;
        }
        if (modelDefinition.has("resource_graph")
                && modelDefinition.get("resource_graph").isJsonObject()) {
            JsonObject resourceGraph = modelDefinition.getAsJsonObject("resource_graph");
            if (resourceGraph.has("relationships") && resourceGraph.get("relationships").isJsonArray()) {
                return resourceGraph.getAsJsonArray("relationships");
            }
        }
        if (modelDefinition.has("relationships") && modelDefinition.get("relationships").isJsonArray()) {
            return modelDefinition.getAsJsonArray("relationships");
        }
        return null;
    }

    private JsonArray parseJsonArray(String value) {
        if (value == null || value.isBlank()) {
            return new JsonArray();
        }
        try {
            JsonElement parsed = JsonParser.parseString(value);
            return parsed.isJsonArray() ? parsed.getAsJsonArray() : new JsonArray();
        } catch (Exception e) {
            logger.warn("[models] could not parse JSON array: {}", e.getMessage());
            return new JsonArray();
        }
    }

    private JsonObject parseJsonObject(String value) {
        if (value == null || value.isBlank()) {
            return new JsonObject();
        }
        try {
            JsonElement parsed = JsonParser.parseString(value);
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
        } catch (Exception e) {
            logger.warn("[models] could not parse JSON object: {}", e.getMessage());
            return new JsonObject();
        }
    }

    private void nullableTimestamp(JsonObject target, String property, Timestamp timestamp) {
        if (timestamp != null) {
            target.addProperty(property, timestamp.toInstant().toString());
        } else {
            target.add(property, null);
        }
    }

    private static JsonArray requireJsonArray(JsonObject params, String key) {
        if (!existsAndNotNull(params, key) || !params.get(key).isJsonArray()) {
            throw new IllegalArgumentException(key + " is required.");
        }
        return params.getAsJsonArray(key);
    }

    private static JsonObject requireJsonObject(JsonObject params, String key) {
        if (!existsAndNotNull(params, key) || !params.get(key).isJsonObject()) {
            throw new IllegalArgumentException(key + " is required.");
        }
        return params.getAsJsonObject(key);
    }

    private static String requireString(ServiceCall serviceCall, String key) {
        JsonObject params = serviceCall.getParams();
        if (!existsAndNotNull(params, key)) {
            throw new IllegalArgumentException(key + " is required.");
        }
        String value = params.get(key).getAsString().trim();
        if (value.isBlank()) {
            throw new IllegalArgumentException(key + " is required.");
        }
        return value;
    }

    private static String optionalString(ServiceCall serviceCall, String key) {
        JsonObject params = serviceCall.getParams();
        if (!existsAndNotNull(params, key)) {
            return null;
        }
        String value = params.get(key).getAsString().trim();
        return value.isBlank() ? null : value;
    }

    private static Integer optionalInteger(ServiceCall serviceCall, String key) {
        JsonObject params = serviceCall.getParams();
        if (!existsAndNotNull(params, key)) {
            return null;
        }
        return params.get(key).getAsInt();
    }

    private static void nullableSetString(PreparedStatement ps, int index, String value) throws Exception {
        if (value == null) {
            ps.setNull(index, java.sql.Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    private static void nullableSetInteger(PreparedStatement ps, int index, Integer value) throws Exception {
        if (value == null) {
            ps.setNull(index, java.sql.Types.INTEGER);
        } else {
            ps.setInt(index, value);
        }
    }

    private static String normalizeValidationStatus(String value) {
        if (value == null || value.isBlank()) {
            return "draft";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!List.of("draft", "valid", "invalid").contains(normalized)) {
            throw new IllegalArgumentException("Unsupported validation_status: " + value);
        }
        return normalized;
    }

    private static boolean isValidated(String validationStatus) {
        return "valid".equals(validationStatus);
    }

    private static String normalizeDialect(String dialect) {
        String normalized = dialect.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "postgres", "postgresql" -> "postgresql";
            case "mysql" -> "mysql";
            case "mssql", "sqlserver", "sql_server" -> "mssql";
            default -> throw new IllegalArgumentException("Unsupported model dialect: " + dialect);
        };
    }

    private static String normalizeDdl(String ddlText) {
        if (ddlText == null) {
            return "";
        }
        return ddlText.replace("\r\n", "\n").trim();
    }
}
