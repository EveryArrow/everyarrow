package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class FoundryTableSelection {
    private FoundryTableSelection() { }
    public static List<SelectedTable> resolve(Connection connection,
                                                     String defaultSchema,
                                                     JsonArray selectedTables) throws SQLException {
        List<SelectedTable> resolved = new ArrayList<>();
        for (JsonElement selected : selectedTables) {
            String reference = selected.getAsString().trim();
            int separator = reference.indexOf('.');
            String requestedSchema = separator > 0 ? reference.substring(0, separator) : null;
            String tableName = separator > 0 ? reference.substring(separator + 1) : reference;

            List<String> matchingSchemas = new ArrayList<>();
            try (ResultSet tables = connection.getMetaData().getTables(null, requestedSchema, tableName, null)) {
                while (tables.next()) {
                    if (!tableName.equals(tables.getString("TABLE_NAME"))) {
                        continue;
                    }
                    String schema = tables.getString("TABLE_SCHEM");
                    if (schema != null
                            && (requestedSchema == null || requestedSchema.equals(schema))
                            && !schema.equals("information_schema")
                            && !schema.startsWith("pg_")
                            && !matchingSchemas.contains(schema)) {
                        matchingSchemas.add(schema);
                    }
                }
            }
            if (defaultSchema != null && matchingSchemas.contains(defaultSchema)) {
                resolved.add(new SelectedTable(defaultSchema, tableName));
            } else if (matchingSchemas.size() == 1) {
                resolved.add(new SelectedTable(matchingSchemas.get(0), tableName));
            } else if (matchingSchemas.isEmpty()) {
                throw new IllegalArgumentException("Selected table was not found: " + reference);
            } else {
                throw new IllegalArgumentException(
                        "Selected table name is ambiguous; include its schema: " + reference);
            }
        }
        return List.copyOf(resolved);
    }

    public record SelectedTable(String schema, String table) {
        public String qualifiedName() {
            return schema + "." + table;
        }
    }



}
