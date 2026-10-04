package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public final class FoundryDataModelMaterializer {
    public static final String CORRELATION_COLUMN = "perch_execution_id";
    public static final String CORRELATION_SCOPE = "most-specific-perch-execution";

    private static final Pattern SIMPLE_IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final String QUOTED_LITERAL = "'(?:''|[^'])*'";
    private static final String SCALAR_LITERAL = "(?:null|true|false|[+-]?\\d+(?:\\.\\d+)?|" + QUOTED_LITERAL + ")";
    private static final String SAFE_CAST_TYPE = "(?:json|jsonb|text|smallint|integer|bigint|numeric|boolean|uuid|date|"
            + "time|timestamp|timestamptz|inet|xid8)(?:\\[\\])?";
    private static final Pattern SAFE_DEFAULT_EXPRESSION = Pattern.compile(
            "(?is)(?:"
                    + SCALAR_LITERAL + "(?:::(?:" + SAFE_CAST_TYPE + "))?|"
                    + "array\\s*\\[\\s*(?:" + SCALAR_LITERAL + "(?:\\s*,\\s*" + SCALAR_LITERAL + ")*)?\\s*\\]"
                    + "(?:::[A-Za-z_][A-Za-z0-9_]*(?:\\[\\])?)?|"
                    + "current_(?:date|timestamp|time)(?:\\(\\d+\\))?|"
                    + "now\\(\\)|statement_timestamp\\(\\)|transaction_timestamp\\(\\)|clock_timestamp\\(\\)|"
                    + "gen_random_uuid\\(\\)|uuid_generate_v4\\(\\)|pg_current_xact_id\\(\\)|inet_client_addr\\(\\)|"
                    + "current_setting\\(\\s*" + QUOTED_LITERAL + "\\s*(?:,\\s*(?:true|false))?\\s*\\)"
                    + ")");
    private static final Pattern ARRAY_CAST = Pattern.compile(
            "(?is)^(array\\s*\\[.*])::[A-Za-z_][A-Za-z0-9_]*\\[\\]$");
    private static final int POSTGRES_IDENTIFIER_MAX_LENGTH = 63;

    private FoundryDataModelMaterializer() {
    }

    public static void dropSchema(Connection connection, String schemaName) throws SQLException {
        validateIdentifier(schemaName, "schema");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA IF EXISTS " + quote(schemaName) + " CASCADE");
        }
    }

    public static List<String> materialize(Connection connection,
                                           String schemaName,
                                           JsonObject modelDefinition) throws SQLException {
        validateIdentifier(schemaName, "schema");
        JsonArray tables = modelDefinition != null
                && modelDefinition.has("tables")
                && modelDefinition.get("tables").isJsonArray()
                ? modelDefinition.getAsJsonArray("tables")
                : new JsonArray();
        if (tables.isEmpty()) {
            throw new SQLException("Model definition does not contain any tables.");
        }
        validateModelDefinition(tables);
        Map<String, List<JsonArray>> uniqueKeysByTable = materializedUniqueKeys(tables);

        List<String> createdTables = new ArrayList<>();
        try (Statement statement = connection.createStatement()) {
            dropSchema(connection, schemaName);
            statement.execute("CREATE SCHEMA " + quote(schemaName));

            for (JsonElement tableElement : tables) {
                JsonObject table = tableElement.getAsJsonObject();
                String tableName = requiredIdentifier(table, "name", "table");
                JsonArray columns = table.getAsJsonArray("columns");
                JsonArray primaryKey = table.has("primary_key") ? table.getAsJsonArray("primary_key") : new JsonArray();
                if (columns == null || columns.isEmpty()) {
                    throw new SQLException("Model table '" + tableName + "' has no columns.");
                }

                List<String> columnDefinitions = new ArrayList<>();
                for (JsonElement columnElement : columns) {
                    JsonObject column = columnElement.getAsJsonObject();
                    String columnName = requiredIdentifier(column, "name", "column");
                    String rawType = column.get("type").getAsString();
                    boolean nullable = !column.has("nullable") || column.get("nullable").getAsBoolean();
                    String defaultClause = "";
                    if (column.has("default_expression") && !column.get("default_expression").isJsonNull()) {
                        String defaultExpression = column.get("default_expression").getAsString().trim();
                        if (!isValidDefaultExpression(defaultExpression)) {
                            throw new SQLException("Unsupported default expression for column '"
                                    + columnName + "': " + defaultExpression);
                        }
                        defaultClause = " DEFAULT " + normalizeDefaultExpression(defaultExpression, rawType);
                    }
                    columnDefinitions.add(
                            quote(columnName) + " " + mapType(rawType)
                                    + defaultClause + (nullable ? "" : " NOT NULL"));
                }
                if (!primaryKey.isEmpty()) {
                    columnDefinitions.add("PRIMARY KEY (" + joinIdentifiers(primaryKey) + ")");
                }
                for (JsonArray uniqueKey : uniqueKeysByTable.getOrDefault(tableName, List.of())) {
                    if (!sameIdentifiers(primaryKey, uniqueKey)) {
                        columnDefinitions.add("UNIQUE (" + joinIdentifiers(uniqueKey) + ")");
                    }
                }

                statement.execute(
                        "CREATE TABLE " + quote(schemaName) + "." + quote(tableName) + " ("
                                + String.join(", ", columnDefinitions) + ")");
                createdTables.add(tableName);
            }

            for (JsonElement tableElement : tables) {
                JsonObject table = tableElement.getAsJsonObject();
                String tableName = requiredIdentifier(table, "name", "table");
                JsonArray foreignKeys = table.has("foreign_keys") && table.get("foreign_keys").isJsonArray()
                        ? table.getAsJsonArray("foreign_keys")
                        : new JsonArray();
                int index = 1;
                for (JsonElement foreignKeyElement : foreignKeys) {
                    JsonObject foreignKey = foreignKeyElement.getAsJsonObject();
                    JsonArray columns = foreignKey.getAsJsonArray("columns");
                    JsonObject references = foreignKey.getAsJsonObject("references");
                    String referencedTable = requiredIdentifier(references, "table", "referenced table");
                    JsonArray referencedColumns = references.getAsJsonArray("columns");
                    statement.execute(
                            "ALTER TABLE " + quote(schemaName) + "." + quote(tableName)
                                    + " ADD CONSTRAINT " + quote("fk_" + tableName + "_" + index++)
                                    + " FOREIGN KEY (" + joinIdentifiers(columns) + ")"
                                    + " REFERENCES " + quote(schemaName) + "." + quote(referencedTable)
                                    + " (" + joinIdentifiers(referencedColumns) + ")");
                }
            }
        }
        ensureCorrelationColumns(connection, schemaName, createdTables);
        return createdTables;
    }

    private static void validateModelDefinition(JsonArray tables) throws SQLException {
        for (JsonElement tableElement : tables) {
            JsonObject table = tableElement.getAsJsonObject();
            String tableName = requiredIdentifier(table, "name", "table");
            JsonArray columns = table.has("columns") && table.get("columns").isJsonArray()
                    ? table.getAsJsonArray("columns")
                    : new JsonArray();
            if (columns.isEmpty()) {
                throw new SQLException("Model table '" + tableName + "' has no columns.");
            }
            for (JsonElement columnElement : columns) {
                JsonObject column = columnElement.getAsJsonObject();
                String columnName = requiredIdentifier(column, "name", "column");
                if (CORRELATION_COLUMN.equalsIgnoreCase(columnName)) {
                    throw new SQLException("Model column '" + CORRELATION_COLUMN
                            + "' is reserved for EveryArrow Perch correlation.");
                }
                if (!column.has("type") || column.get("type").isJsonNull()) {
                    throw new SQLException("Model column '" + columnName + "' is missing a type.");
                }
                if (column.has("default_expression") && !column.get("default_expression").isJsonNull()) {
                    String defaultExpression = column.get("default_expression").getAsString().trim();
                    if (!isValidDefaultExpression(defaultExpression)) {
                        throw new SQLException("Unsupported default expression for column '"
                                + columnName + "': " + defaultExpression);
                    }
                }
            }

            if (table.has("primary_key") && table.get("primary_key").isJsonArray()) {
                JsonArray primaryKey = table.getAsJsonArray("primary_key");
                if (!primaryKey.isEmpty()) {
                    joinIdentifiers(primaryKey);
                }
            }

            JsonArray uniqueConstraints = table.has("unique_constraints")
                    && table.get("unique_constraints").isJsonArray()
                    ? table.getAsJsonArray("unique_constraints")
                    : new JsonArray();
            for (JsonElement uniqueElement : uniqueConstraints) {
                if (!uniqueElement.isJsonArray()) {
                    throw new SQLException("Model unique constraint must be a column array.");
                }
                joinIdentifiers(uniqueElement.getAsJsonArray());
            }

            JsonArray foreignKeys = table.has("foreign_keys") && table.get("foreign_keys").isJsonArray()
                    ? table.getAsJsonArray("foreign_keys")
                    : new JsonArray();
            for (JsonElement foreignKeyElement : foreignKeys) {
                JsonObject foreignKey = foreignKeyElement.getAsJsonObject();
                joinIdentifiers(foreignKey.getAsJsonArray("columns"));
                JsonObject references = foreignKey.getAsJsonObject("references");
                requiredIdentifier(references, "table", "referenced table");
                joinIdentifiers(references.getAsJsonArray("columns"));
            }
        }
    }

    static Map<String, List<JsonArray>> materializedUniqueKeys(JsonArray tables) throws SQLException {
        Map<String, List<JsonArray>> uniqueKeys = new LinkedHashMap<>();
        for (JsonElement tableElement : tables) {
            JsonObject table = tableElement.getAsJsonObject();
            String tableName = requiredIdentifier(table, "name", "table");
            uniqueKeys.putIfAbsent(tableName, new ArrayList<>());
            JsonArray explicitConstraints = table.has("unique_constraints")
                    && table.get("unique_constraints").isJsonArray()
                    ? table.getAsJsonArray("unique_constraints")
                    : new JsonArray();
            for (JsonElement constraint : explicitConstraints) {
                addUniqueKey(uniqueKeys.get(tableName), constraint.getAsJsonArray());
            }
        }

        for (JsonElement tableElement : tables) {
            JsonObject table = tableElement.getAsJsonObject();
            JsonArray foreignKeys = table.has("foreign_keys") && table.get("foreign_keys").isJsonArray()
                    ? table.getAsJsonArray("foreign_keys")
                    : new JsonArray();
            for (JsonElement foreignKeyElement : foreignKeys) {
                JsonObject references = foreignKeyElement.getAsJsonObject()
                        .getAsJsonObject("references");
                String referencedTable = requiredIdentifier(references, "table", "referenced table");
                List<JsonArray> referencedKeys = uniqueKeys.get(referencedTable);
                if (referencedKeys != null) {
                    addUniqueKey(referencedKeys, references.getAsJsonArray("columns"));
                }
            }
        }
        return uniqueKeys;
    }

    private static void addUniqueKey(List<JsonArray> keys, JsonArray candidate) {
        for (JsonArray existing : keys) {
            if (sameIdentifiers(existing, candidate)) {
                return;
            }
        }
        keys.add(candidate.deepCopy());
    }

    private static boolean sameIdentifiers(JsonArray left, JsonArray right) {
        if (left == null || right == null || left.size() != right.size()) {
            return false;
        }
        for (int i = 0; i < left.size(); i++) {
            if (!left.get(i).getAsString().equals(right.get(i).getAsString())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Idempotently applies the generated-table Perch correlation contract.
     */
    public static void ensureCorrelationColumns(
            Connection connection,
            String schemaName,
            List<String> tableNames) throws SQLException {
        validateIdentifier(schemaName, "schema");
        if (tableNames == null) {
            throw new SQLException("Table names are required for Perch correlation migration.");
        }

        for (String tableName : tableNames) {
            validateIdentifier(tableName, "table");
            validateExistingCorrelationColumn(connection, schemaName, tableName);
            try (Statement statement = connection.createStatement()) {
                for (String sql : correlationMigrationSql(schemaName, tableName)) {
                    statement.execute(sql);
                }
            }
        }
    }

    public static List<String> correlationMigrationSql(String schemaName, String tableName) throws SQLException {
        validateIdentifier(schemaName, "schema");
        validateIdentifier(tableName, "table");
        String qualifiedTable = quote(schemaName) + "." + quote(tableName);
        return List.of(
                "ALTER TABLE " + qualifiedTable
                        + " ADD COLUMN IF NOT EXISTS " + quote(CORRELATION_COLUMN) + " uuid",
                "CREATE INDEX IF NOT EXISTS " + quote(correlationIndexName(tableName))
                        + " ON " + qualifiedTable + " (" + quote(CORRELATION_COLUMN) + ")");
    }

    public static String correlationIndexName(String tableName) throws SQLException {
        validateIdentifier(tableName, "table");
        String desired = "idx_" + tableName + "_" + CORRELATION_COLUMN;
        if (desired.length() <= POSTGRES_IDENTIFIER_MAX_LENGTH) {
            return desired;
        }
        String suffix = "_" + Integer.toUnsignedString(desired.hashCode(), 16);
        return desired.substring(0, POSTGRES_IDENTIFIER_MAX_LENGTH - suffix.length()) + suffix;
    }

    private static void validateExistingCorrelationColumn(
            Connection connection,
            String schemaName,
            String tableName) throws SQLException {
        String sql = """
                SELECT data_type, is_nullable
                FROM information_schema.columns
                WHERE table_schema = ?
                  AND table_name = ?
                  AND column_name = ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, schemaName);
            statement.setString(2, tableName);
            statement.setString(3, CORRELATION_COLUMN);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return;
                }
                String dataType = result.getString("data_type");
                String nullable = result.getString("is_nullable");
                if (!"uuid".equalsIgnoreCase(dataType) || !"YES".equalsIgnoreCase(nullable)) {
                    throw new SQLException("Existing " + schemaName + "." + tableName + "."
                            + CORRELATION_COLUMN + " must be nullable uuid.");
                }
            }
        }
    }

    private static String requiredIdentifier(JsonObject object, String key, String label) throws SQLException {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
            throw new SQLException("Model " + label + " is missing.");
        }
        String value = object.get(key).getAsString();
        validateIdentifier(value, label);
        return value;
    }

    private static String joinIdentifiers(JsonArray identifiers) throws SQLException {
        if (identifiers == null || identifiers.isEmpty()) {
            throw new SQLException("Model key definition is empty.");
        }
        List<String> values = new ArrayList<>();
        for (JsonElement identifier : identifiers) {
            String value = identifier.getAsString();
            validateIdentifier(value, "column");
            values.add(quote(value));
        }
        return String.join(", ", values);
    }

    public static boolean isValidIdentifier(String value) {
        return value != null
                && value.length() <= POSTGRES_IDENTIFIER_MAX_LENGTH
                && SIMPLE_IDENTIFIER.matcher(value).matches();
    }

    public static boolean isValidDefaultExpression(String value) {
        return value != null && SAFE_DEFAULT_EXPRESSION.matcher(value.trim()).matches();
    }

    public static String normalizeDefaultExpression(String value, String rawType) {
        String expression = value.trim();
        var arrayCast = ARRAY_CAST.matcher(expression);
        if (arrayCast.matches()) {
            return arrayCast.group(1) + "::" + mapType(rawType);
        }
        return expression;
    }

    private static void validateIdentifier(String value, String label) throws SQLException {
        if (!isValidIdentifier(value)) {
            throw new SQLException("Invalid " + label + " identifier '" + value
                    + "'. Use at most 63 letters, numbers, or underscores and start with a letter or underscore.");
        }
    }

    private static String mapType(String rawType) {
        String normalized = rawType.trim().toLowerCase(Locale.ROOT);
        if (normalized.endsWith("[]")) {
            return mapType(normalized.substring(0, normalized.length() - 2)) + "[]";
        }
        if (normalized.matches(".*\\b(bigint|bigserial)\\b.*")) return "bigint";
        if (normalized.matches(".*\\b(smallint|smallserial)\\b.*")) return "smallint";
        if (normalized.matches(".*\\b(int|integer|serial)\\b.*")) return "integer";
        if (normalized.contains("uniqueidentifier") || normalized.contains("uuid")) return "uuid";
        if (normalized.contains("boolean") || normalized.contains("bool") || normalized.equals("bit")) return "boolean";
        if (normalized.contains("timestamptz") || normalized.contains("timestamp with time zone")) {
            return "timestamp with time zone";
        }
        if (normalized.contains("timestamp") || normalized.contains("datetime")) return "timestamp without time zone";
        if (normalized.equals("date")) return "date";
        if (normalized.equals("inet")) return "inet";
        if (normalized.equals("xid8")) return "xid8";
        if (normalized.contains("double") || normalized.contains("float") || normalized.equals("real")) {
            return "double precision";
        }
        if (normalized.contains("decimal") || normalized.contains("numeric") || normalized.contains("money")) {
            return copyPrecision(normalized, "numeric");
        }
        if (normalized.contains("json")) return "jsonb";
        if (normalized.contains("char") || normalized.contains("varchar") || normalized.contains("nvarchar")) {
            return copyPrecision(normalized, "varchar");
        }
        return "text";
    }

    private static String copyPrecision(String normalized, String baseType) {
        int start = normalized.indexOf('(');
        int end = normalized.indexOf(')', start + 1);
        return start > 0 && end > start ? baseType + normalized.substring(start, end + 1) : baseType;
    }

    private static String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }
}
