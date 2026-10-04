package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.google.gson.JsonObject;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class FoundryDbScanner {
    private FoundryDbScanner() {
    }

    public static List<DbDiscoveredService> scanGeneratedFunctions(Connection connection, String database,
            Collection<String> schemas, boolean modelBackedCorrelation,
            Map<String, JsonObject> requestSchemas) throws Exception {
        if (requestSchemas.isEmpty()) return List.of();
        return selectGeneratedFunctions(
                scanDatabase(connection, database, schemas, modelBackedCorrelation, requestSchemas),
                requestSchemas.keySet());
    }

    static List<DbDiscoveredService> selectGeneratedFunctions(List<DbDiscoveredService> discovered,
                                                              Set<String> generatedKeys) {
        List<DbDiscoveredService> selected = new ArrayList<>();
        Set<String> found = new LinkedHashSet<>();
        for (DbDiscoveredService service : discovered) {
            String key = FoundryRequestSchemaGenerator.key(service.schema(), service.function());
            if (!generatedKeys.contains(key)) continue;
            if (!found.add(key)) throw new IllegalStateException("Ambiguous generated function: " + key);
            selected.add(service);
        }
        Set<String> missing = new LinkedHashSet<>(generatedKeys);
        missing.removeAll(found);
        if (!missing.isEmpty()) throw new IllegalStateException("Generated functions were not discovered: " + missing);
        return List.copyOf(selected);
    }

    public static List<DbDiscoveredService> scanDatabase(Connection conn,
                                                         String dbName,
                                                         Collection<String> schemas) throws Exception {
        return scanDatabase(conn, dbName, schemas, false);
    }

    public static List<DbDiscoveredService> scanDatabase(
            Connection conn,
            String dbName,
            Collection<String> schemas,
            boolean modelBackedCorrelation) throws Exception {
        return scanDatabase(conn, dbName, schemas, modelBackedCorrelation, Map.of());
    }

    public static List<DbDiscoveredService> scanDatabase(
            Connection conn,
            String dbName,
            Collection<String> schemas,
            boolean modelBackedCorrelation,
            Map<String, JsonObject> requestSchemas) throws Exception {
        List<DbDiscoveredService> list = new ArrayList<>();
        Set<String> schemaFilter = normalizeSchemas(schemas);

        String sql = """
                    SELECT
                        n.nspname AS schema_name,
                        p.proname AS function_name,
                        pg_get_functiondef(p.oid) AS definition,
                        CASE
                            WHEN bool_or(t_in.typname = 'jsonb') OR t_ret.typname = 'jsonb' THEN 'jsonb'
                            ELSE 'json'
                        END AS json_type
                    FROM pg_proc p
                        JOIN pg_namespace n ON n.oid = p.pronamespace
                        JOIN pg_type t_ret ON t_ret.oid = p.prorettype
                        JOIN LATERAL unnest(p.proargtypes) arg(oid) ON TRUE
                        JOIN pg_type t_in ON t_in.oid = arg.oid
                    WHERE t_in.typname IN ('json', 'jsonb')
                      AND t_ret.typname IN ('json', 'jsonb')
                      AND n.nspname NOT IN ('pg_catalog', 'information_schema')
                    GROUP BY n.nspname, p.proname, p.oid, t_ret.typname
                    ORDER BY n.nspname, p.proname;
                """;

        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String schema = rs.getString("schema_name");
                if (!schemaFilter.isEmpty() && !schemaFilter.contains(schema)) {
                    continue;
                }

                String fn = rs.getString("function_name");
                String def = rs.getString("definition");
                String jsonType = rs.getString("json_type");
                String serviceType = dbName + "." + schema + "." + fn;
                ServiceCallDefinition.Annotations annotations =
                        modelBackedCorrelation ? correlationAnnotations(fn) : null;

                list.add(new DbDiscoveredService(
                        dbName,
                        schema,
                        fn,
                        serviceType,
                        inferHttpMethod(
                                fn,
                                requestSchemas.get(FoundryRequestSchemaGenerator.key(schema, fn))),
                        inferRoutePath(fn),
                        inferDescription(def),
                        def,
                        jsonType,
                        annotations));
            }
        }

        return list;
    }

    static ServiceCallDefinition.Annotations correlationAnnotations(String functionName) {
        if (functionName == null) {
            return null;
        }
        String normalized = functionName.toLowerCase();
        if (!normalized.endsWith("_insert")
                && !normalized.endsWith("_upsert")
                && !normalized.endsWith("_update")) {
            return null;
        }
        ServiceCallDefinition.Annotations annotations = new ServiceCallDefinition.Annotations();
        annotations.databaseCorrelation = new ServiceCallDefinition.DatabaseCorrelationMeta();
        annotations.databaseCorrelation.column = FoundryDataModelMaterializer.CORRELATION_COLUMN;
        annotations.databaseCorrelation.scope = FoundryDataModelMaterializer.CORRELATION_SCOPE;
        return annotations;
    }

    private static Set<String> normalizeSchemas(Collection<String> schemas) {
        if (schemas == null || schemas.isEmpty()) {
            return Set.of();
        }

        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String schema : schemas) {
            if (schema != null && !schema.isBlank()) {
                normalized.add(schema.trim());
            }
        }
        return normalized;
    }

    static String inferHttpMethod(String fn) {
        return inferHttpMethod(fn, null);
    }

    static String inferHttpMethod(String fn, JsonObject requestSchema) {
        String generatedMethod = generatedOperationMethod(requestSchema);
        if (generatedMethod != null) {
            return generatedMethod;
        }
        String lower = fn.toLowerCase();
        if (lower.startsWith("get_")
                || lower.startsWith("list_")
                || lower.endsWith("_get")) {
            return "GET";
        }
        if (lower.startsWith("delete_") || lower.endsWith("_delete")) {
            return "DELETE";
        }
        if (lower.startsWith("update_") || lower.endsWith("_update") || lower.endsWith("_update_list")) {
            return "PATCH";
        }
        if (lower.startsWith("create_") || lower.startsWith("insert_") || lower.endsWith("_create")) {
            return "POST";
        }
        return "POST";
    }

    private static String generatedOperationMethod(JsonObject requestSchema) {
        if (requestSchema == null || !requestSchema.has("x-foundry-operation")) {
            return null;
        }
        return switch (requestSchema.get("x-foundry-operation").getAsString()) {
            case "select_one", "select_all", "select_by_fk", "select_many", "count", "count_by_fk", "exists" -> "GET";
            case "insert", "upsert" -> "POST";
            case "update", "update_list" -> "PATCH";
            case "delete", "hard_delete" -> "DELETE";
            default -> null;
        };
    }

    private static String inferRoutePath(String fn) {
        String lower = fn.toLowerCase();
        String[] verbPrefixes = {"create_", "insert_", "get_", "list_", "update_", "delete_", "check_", "process_"};
        String resource = lower;
        for (String prefix : verbPrefixes) {
            if (lower.startsWith(prefix)) {
                resource = lower.substring(prefix.length());
                break;
            }
        }

        String path = "/" + resource.replace("_", "-");
        if (lower.startsWith("delete_")) {
            path = path + "/{id}";
        }
        return path;
    }

    private static String inferDescription(String def) {
        int idx = def.indexOf("--");
        if (idx >= 0) {
            String comment = def.substring(idx + 2).trim();
            int nl = comment.indexOf('\n');
            return nl > 0 ? comment.substring(0, nl).trim() : comment;
        }
        return "Auto-discovered Postgres function";
    }
}
