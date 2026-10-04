package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.everyarrow.utilities.db.MetadataUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

/** Reads the saved per-table configuration at both creation and regeneration. */
public final class FoundryTableConfiguration {
    private FoundryTableConfiguration() { }

    public record TableOptions(List<String> functions, SoftDeleteColumns softDelete) {
        public TableOptions { functions = List.copyOf(functions); }
    }

    public record SoftDeleteColumns(String deletedColumn, String deletedAtColumn) {
        public SoftDeleteColumns {
            if (deletedColumn == null || deletedColumn.isBlank() || deletedAtColumn == null || deletedAtColumn.isBlank()) {
                throw new IllegalArgumentException("Soft Delete requires both deletion columns.");
            }
            if (deletedColumn.equals(deletedAtColumn)) {
                throw new IllegalArgumentException("Soft Delete requires two different columns.");
            }
        }

        public void validate(MetadataUtils.TableMetadata metadata) {
            new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(deletedColumn, deletedAtColumn)
                    .validate(metadata);
        }
    }
    public static Map<String, List<String>> parseFunctions(JsonObject configuration) {
        Map<String, List<String>> tables = new LinkedHashMap<>();
        for (var entry : parse(configuration).entrySet()) {
            if (entry.getValue().softDelete() != null) {
                throw new IllegalStateException("Soft-delete policy must be passed to every generated action; action-only generation cannot discard it.");
            }
            tables.put(entry.getKey(), entry.getValue().functions());
        }
        return Map.copyOf(tables);
    }

    public static Map<String, TableOptions> parse(JsonObject configuration) {
        Map<String, TableOptions> tables = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : configuration.entrySet()) {
            String table = entry.getKey();
            if (table.isBlank()) {
                throw new IllegalArgumentException("Table configuration requires a table name.");
            }
            JsonElement actions = entry.getValue();
            SoftDeleteColumns policy = null;
            if (actions.isJsonObject()) {
                JsonObject options = actions.getAsJsonObject();
                if (!Set.of("functions", "soft_delete").containsAll(options.keySet())) {
                    throw new IllegalArgumentException("Unknown table configuration option for '" + table + "'.");
                }
                actions = options.get("functions");
                if (options.has("soft_delete")) {
                    JsonElement value = options.get("soft_delete");
                    if (!value.isJsonObject()) throw new IllegalArgumentException("soft_delete must contain both column names.");
                    JsonObject columns = value.getAsJsonObject();
                    if (!columns.keySet().equals(Set.of("deleted_column", "deleted_at_column"))) {
                        throw new IllegalArgumentException("soft_delete requires deleted_column and deleted_at_column.");
                    }
                    policy = new SoftDeleteColumns(columnName(columns, "deleted_column"), columnName(columns, "deleted_at_column"));
                }
            }
            if (actions == null || !actions.isJsonArray()) {
                throw new IllegalArgumentException("Functions for table '" + table + "' must be an array of action names.");
            }
            List<String> functions = new ArrayList<>();
            for (JsonElement action : actions.getAsJsonArray()) {
                if (!action.isJsonPrimitive() || !action.getAsJsonPrimitive().isString()) {
                    throw new IllegalArgumentException("Functions for table '" + table + "' must contain only action names.");
                }
                functions.add(action.getAsString());
            }
            var normalized = FoundrySqlFunctionGenerator.normalizeRequestedFunctions(functions);
            if (normalized.contains("upsert") && (normalized.contains("insert") || normalized.contains("update"))) {
                throw new IllegalArgumentException("Table '" + table + "': choose Upsert or Insert + Update, not both.");
            }
            if (policy == null && normalized.contains("delete")) {
                throw new IllegalArgumentException("Soft Delete requires explicitly configured deletion flag and date columns.");
            }
            if (policy != null && normalized.contains("hard_delete")) {
                throw new IllegalArgumentException("Hard Delete cannot be combined with a soft-delete policy.");
            }
            tables.put(table, new TableOptions(normalized, policy));
        }
        return Map.copyOf(tables);
    }

    private static String columnName(JsonObject columns, String name) {
        JsonElement value = columns.get(name);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(name + " must be a column name.");
        }
        return value.getAsString();
    }
}
