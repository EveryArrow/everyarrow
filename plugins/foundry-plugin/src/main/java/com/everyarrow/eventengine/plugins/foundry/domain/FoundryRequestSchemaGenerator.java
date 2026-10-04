package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.MetadataUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Builds the request JSON contract at the same boundary that owns generated
 * PostgreSQL function shapes and JDBC column metadata.
 */
public final class FoundryRequestSchemaGenerator {
    static final String JSON_SCHEMA_DRAFT = "https://json-schema.org/draft/2020-12/schema";

    private FoundryRequestSchemaGenerator() {
    }

    static Map<String, JsonObject> generate(
            String schema,
            String table,
            MetadataUtils.TableMetadata metadata,
            List<String> functions,
            List<String> foreignKeys) {
        return generate(schema, table, metadata, functions, foreignKeys, null);
    }

    static Map<String, JsonObject> generate(String schema, String table, MetadataUtils.TableMetadata metadata,
                                            List<String> functions, List<String> foreignKeys,
                                            FoundryTableConfiguration.SoftDeleteColumns softDelete) {
        return generateGrouped(schema, table, metadata, functions,
                foreignKeys.stream().map(List::of).toList(), softDelete);
    }

    static Map<String, JsonObject> generateGrouped(String schema, String table, MetadataUtils.TableMetadata metadata,
            List<String> functions, List<List<String>> foreignKeys,
            FoundryTableConfiguration.SoftDeleteColumns softDelete) {
        Map<String, JsonObject> schemas = new LinkedHashMap<>();
        for (String function : functions) {
            switch (function) {
                case "insert" -> put(schemas, schema, function, table + "_insert",
                        rowOrRows(table + " insert request",
                                rowSchema(metadata, withoutLifecycleColumns(metadata.getInsertInputColumns(), softDelete),
                                        withoutLifecycleColumns(metadata.getRequiredInsertColumns(), softDelete)), 1000));
                case "update" -> put(schemas, schema, function, table + "_update",
                        rowOrRows(table + " update request",
                                rowSchema(metadata, updateInputColumns(metadata).stream()
                                        .filter(column -> softDelete == null || (!column.equals(softDelete.deletedColumn())
                                                && !column.equals(softDelete.deletedAtColumn()))).toList(), metadata.getPrimaryKeys()), 10));
                case "update_list" -> put(schemas, schema, function, table + "_update_list",
                        updateListSchema(table, metadata, softDelete));
                case "upsert" -> put(schemas, schema, function, table + "_upsert",
                        rowOrRows(table + " upsert request",
                                rowSchema(metadata, withoutLifecycleColumns(metadata.getInsertInputColumns(), softDelete), metadata.getPrimaryKeys()), 1000));
                case "delete" -> put(schemas, schema, function, table + "_delete",
                        identifierSchema(table + " delete request", metadata));
                case "hard_delete" -> put(schemas, schema, function, table + "_hard_delete",
                        identifierSchema(table + " hard-delete request", metadata));
                case "select_one" -> put(schemas, schema, function, table + "_select_one",
                        identifierSchema(table + " select-one request", metadata));
                case "select_many" -> put(schemas, schema, function, table + "_select_many",
                        idsSchema(table + " select-many request", metadata));
                case "select_all" -> put(schemas, schema, function, table + "_select_all_with_filters",
                        pageSchema(table + " select-all filters", metadata));
                case "count" -> put(schemas, schema, function, table + "_count",
                        filterSchema(table + " count filters", metadata, false));
                case "exists" -> put(schemas, schema, function, table + "_exists",
                        filterSchema(table + " exists filters", metadata, true));
                case "select_by_fk" -> foreignKeys.forEach(foreignKey ->
                        put(schemas, schema, function, table + "_select_by_" + String.join("_", foreignKey),
                                foreignKeyPageSchema(
                                        table + " select-by-" + foreignKey + " request",
                                        metadata,
                                        foreignKey)));
                case "count_by_fk" -> foreignKeys.forEach(foreignKey ->
                        put(schemas, schema, function, table + "_count_by_" + String.join("_", foreignKey),
                                fieldsSchema(
                                        table + " count-by-" + foreignKey + " request",
                                        metadata,
                                        foreignKey)));
                default -> throw new IllegalArgumentException("Unsupported Foundry function type: " + function);
            }
        }
        schemas.values().forEach(contract -> {
            contract.addProperty("x-foundry-table", table);
            contract.addProperty("x-foundry-schema", schema);
        });
        return schemas;
    }

    public static String key(String schema, String function) {
        return schema + "." + function;
    }

    /** PostgreSQL stores at most 63 UTF-8 bytes, clipping at a character boundary. */
    static String storedFunctionName(String function) {
        String folded = function.toLowerCase(Locale.ROOT);
        int bytes = 0;
        int end = 0;
        while (end < folded.length()) {
            int codePoint = folded.codePointAt(end);
            int width = codePoint <= 0x7f ? 1 : codePoint <= 0x7ff ? 2 : codePoint <= 0xffff ? 3 : 4;
            if (bytes + width > 63) break;
            bytes += width;
            end += Character.charCount(codePoint);
        }
        return folded.substring(0, end);
    }

    private static List<String> withoutLifecycleColumns(List<String> columns, FoundryTableConfiguration.SoftDeleteColumns policy) {
        return columns.stream().filter(column -> policy == null || (!column.equals(policy.deletedColumn())
                && !column.equals(policy.deletedAtColumn()))).toList();
    }

    private static void put(
            Map<String, JsonObject> schemas,
            String schema,
            String operation,
            String function,
            JsonObject requestSchema) {
        // Generated function names follow PostgreSQL unquoted-name folding, even for mixed-case tables.
        function = storedFunctionName(function);
        requestSchema.addProperty("x-foundry-operation", operation);
        requestSchema.addProperty("x-postgresql-function", key(schema, function));
        if (schemas.putIfAbsent(key(schema, function), requestSchema) != null) {
            throw new IllegalArgumentException("Generated function names collide after PostgreSQL identifier normalization: "
                    + key(schema, function));
        }
    }

    private static JsonObject rowOrRows(String title, JsonObject row, int maxItems) {
        JsonObject array = new JsonObject();
        array.addProperty("type", "array");
        array.addProperty("minItems", 1);
        array.addProperty("maxItems", maxItems);
        array.add("items", row.deepCopy());

        JsonArray variants = new JsonArray();
        variants.add(row);
        variants.add(array);

        JsonObject schema = document(title);
        schema.add("oneOf", variants);
        return schema;
    }

    private static JsonObject updateListSchema(String table, MetadataUtils.TableMetadata metadata,
                                                FoundryTableConfiguration.SoftDeleteColumns softDelete) {
        String primaryKey = requirePrimaryKey(metadata, table);
        Set<String> excluded = new LinkedHashSet<>(metadata.getPrimaryKeys());
        excluded.addAll(metadata.getGeneratedColumns());
        excluded.addAll(metadata.getIdentityColumns());
        if (softDelete != null) {
            excluded.add(softDelete.deletedColumn());
            excluded.add(softDelete.deletedAtColumn());
        }
        List<String> mutableColumns = metadata.getAllColumns().stream()
                .filter(column -> !excluded.contains(column))
                .toList();

        JsonObject ids = new JsonObject();
        ids.addProperty("type", "array");
        ids.addProperty("minItems", 1);
        ids.addProperty("maxItems", 10_000);
        ids.addProperty("uniqueItems", true);
        ids.add("items", metadata.getPrimaryKeys().size() == 1 ? columnSchema(metadata, primaryKey)
                : rowSchema(metadata, metadata.getPrimaryKeys(), metadata.getPrimaryKeys()));

        JsonObject changes = rowSchema(metadata, mutableColumns, List.of());
        changes.addProperty("minProperties", 1);

        JsonObject properties = new JsonObject();
        properties.add("ids", ids);
        properties.add("changes", changes);

        JsonObject schema = objectDocument(table + " update-list request", properties, List.of("ids", "changes"));
        return schema;
    }

    private static List<String> updateInputColumns(MetadataUtils.TableMetadata metadata) {
        Set<String> generatedColumns = metadata.getGeneratedColumns();
        Set<String> identityColumns = metadata.getIdentityColumns();
        return metadata.getAllColumns().stream()
                .filter(column -> metadata.getPrimaryKeys().contains(column)
                        || (!generatedColumns.contains(column) && !identityColumns.contains(column)))
                .toList();
    }

    private static JsonObject identifierSchema(String title, MetadataUtils.TableMetadata metadata) {
        requirePrimaryKey(metadata, title);
        JsonObject row = rowSchema(metadata, metadata.getPrimaryKeys(), metadata.getPrimaryKeys());
        return objectDocument(title, row.getAsJsonObject("properties"), metadata.getPrimaryKeys());
    }

    private static JsonObject idsSchema(String title, MetadataUtils.TableMetadata metadata) {
        String primaryKey = requirePrimaryKey(metadata, title);
        JsonObject ids = new JsonObject();
        ids.addProperty("type", "array");
        ids.addProperty("minItems", 1);
        ids.addProperty("uniqueItems", true);
        ids.addProperty("maxItems", 10_000);
        ids.add("items", metadata.getPrimaryKeys().size() == 1 ? columnSchema(metadata, primaryKey)
                : rowSchema(metadata, metadata.getPrimaryKeys(), metadata.getPrimaryKeys()));

        JsonObject properties = new JsonObject();
        properties.add("ids", ids);
        return objectDocument(title, properties, List.of("ids"));
    }

    private static JsonObject filterSchema(
            String title,
            MetadataUtils.TableMetadata metadata,
            boolean requireFilter) {
        JsonObject schema = document(title);
        JsonObject row = rowSchema(metadata, metadata.getAllColumns(), List.of());
        schema.addProperty("type", "object");
        JsonObject filters = new JsonObject();
        row.getAsJsonObject("properties").entrySet().forEach(entry ->
                filters.add("filter." + entry.getKey(), entry.getValue()));
        schema.add("properties", filters);
        schema.addProperty("additionalProperties", false);
        if (requireFilter) {
            schema.addProperty("minProperties", 1);
        }
        return schema;
    }

    private static JsonObject fieldsSchema(
            String title,
            MetadataUtils.TableMetadata metadata,
            List<String> fields) {
        JsonObject properties = new JsonObject();
        fields.forEach(field -> properties.add(field, columnSchema(metadata, field)));
        return objectDocument(title, properties, fields);
    }

    private static JsonObject pageSchema(String title, MetadataUtils.TableMetadata metadata) {
        return withPageControls(filterSchema(title, metadata, false));
    }

    private static JsonObject foreignKeyPageSchema(String title, MetadataUtils.TableMetadata metadata,
                                                   List<String> fields) {
        JsonObject properties = new JsonObject();
        fields.forEach(field -> properties.add("filter." + field, columnSchema(metadata, field)));
        return withPageControls(objectDocument(title, properties,
                fields.stream().map(field -> "filter." + field).toList()));
    }

    private static JsonObject withPageControls(JsonObject schema) {
        JsonObject properties = new JsonObject();
        JsonObject page = new JsonObject();
        page.addProperty("type", "integer");
        page.addProperty("minimum", 1);
        page.addProperty("default", 1);
        properties.add("page", page);
        JsonObject size = new JsonObject();
        size.addProperty("type", "integer");
        size.addProperty("minimum", 1);
        size.addProperty("maximum", 200);
        size.addProperty("default", 50);
        properties.add("page_size", size);
        schema.getAsJsonObject("properties").entrySet().forEach(entry -> properties.add(entry.getKey(), entry.getValue()));
        schema.add("properties", properties);
        return schema;
    }

    private static JsonObject rowSchema(
            MetadataUtils.TableMetadata metadata,
            List<String> columns,
            List<String> requiredColumns) {
        JsonObject properties = new JsonObject();
        for (String column : columns) {
            properties.add(column, columnSchema(metadata, column));
        }

        JsonObject row = new JsonObject();
        row.addProperty("type", "object");
        row.add("properties", properties);
        row.addProperty("additionalProperties", false);
        addRequired(row, requiredColumns.stream().filter(columns::contains).toList());
        return row;
    }

    private static JsonObject objectDocument(
            String title,
            JsonObject properties,
            List<String> requiredFields) {
        JsonObject schema = document(title);
        schema.addProperty("type", "object");
        schema.add("properties", properties);
        schema.addProperty("additionalProperties", false);
        addRequired(schema, requiredFields);
        return schema;
    }

    private static JsonObject document(String title) {
        JsonObject schema = new JsonObject();
        schema.addProperty("$schema", JSON_SCHEMA_DRAFT);
        schema.addProperty("title", title);
        return schema;
    }

    private static void addRequired(JsonObject schema, List<String> fields) {
        if (fields.isEmpty()) {
            return;
        }
        JsonArray required = new JsonArray();
        fields.forEach(required::add);
        schema.add("required", required);
    }

    private static JsonObject columnSchema(MetadataUtils.TableMetadata metadata, String column) {
        String postgresType = metadata.getColumnTypes().get(column);
        if (postgresType == null || postgresType.isBlank()) {
            throw new IllegalArgumentException("Missing PostgreSQL type for column: " + column);
        }
        JsonObject schema = typeSchema(postgresType);
        MetadataUtils.ColumnMetadata columnMetadata = metadata.getColumnsByName().get(column);
        if (columnMetadata != null && Boolean.TRUE.equals(columnMetadata.getNullable())
                && !metadata.getPrimaryKeys().contains(column) && schema.has("type")) {
            JsonArray types = new JsonArray();
            types.add(schema.get("type").getAsString());
            types.add("null");
            schema.add("type", types);
        }
        schema.addProperty("x-postgresql-type", postgresType);
        return schema;
    }

    static JsonObject typeSchema(String postgresType) {
        String type = postgresType.trim().toLowerCase(Locale.ROOT);
        if (type.startsWith("_") || type.endsWith("[]")) {
            String elementType = type.startsWith("_")
                    ? type.substring(1)
                    : type.substring(0, type.length() - 2);
            JsonObject array = new JsonObject();
            array.addProperty("type", "array");
            array.add("items", typeSchema(elementType));
            return array;
        }

        JsonObject schema = new JsonObject();
        if (containsAny(type, "smallint", "int2", "integer", "int4", "serial", "smallserial")) {
            schema.addProperty("type", "integer");
            schema.addProperty("format", "int32");
        } else if (containsAny(type, "bigint", "int8", "bigserial")) {
            schema.addProperty("type", "integer");
            schema.addProperty("format", "int64");
        } else if (containsAny(type, "numeric", "decimal", "real", "float", "double", "money")) {
            schema.addProperty("type", "number");
        } else if (containsAny(type, "boolean", "bool")) {
            schema.addProperty("type", "boolean");
        } else if (type.equals("uuid")) {
            schema.addProperty("type", "string");
            schema.addProperty("format", "uuid");
        } else if (type.equals("date")) {
            schema.addProperty("type", "string");
            schema.addProperty("format", "date");
        } else if (type.contains("timestamp")) {
            schema.addProperty("type", "string");
            schema.addProperty("format", "date-time");
        } else if (type.startsWith("time")) {
            schema.addProperty("type", "string");
            schema.addProperty("format", "time");
        } else if (type.equals("bytea")) {
            schema.addProperty("type", "string");
            schema.addProperty("contentEncoding", "base64");
        } else if (!type.equals("json") && !type.equals("jsonb")) {
            schema.addProperty("type", "string");
        }
        return schema;
    }

    private static boolean containsAny(String value, String... candidates) {
        for (String candidate : candidates) {
            if (value.equals(candidate) || value.startsWith(candidate + "(") || value.startsWith(candidate + " ")) {
                return true;
            }
        }
        return false;
    }

    private static String requirePrimaryKey(MetadataUtils.TableMetadata metadata, String table) {
        if (metadata.getPrimaryKeys().isEmpty()) {
            throw new IllegalArgumentException("Primary key is required for " + table);
        }
        return metadata.getPrimaryKeys().get(0);
    }
}
