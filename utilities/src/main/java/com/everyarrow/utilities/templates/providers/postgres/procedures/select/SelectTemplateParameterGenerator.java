/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.Locale;
import com.everyarrow.utilities.db.MetadataUtils;

public class SelectTemplateParameterGenerator {

    static Map<String, String> generateFilterSubstitutions(MetadataUtils.TableMetadata metadata,
                                                          String schema, String tableName, String suffix) {
        return generateFilterSubstitutions(metadata, schema, tableName, suffix, "");
    }

    static Map<String, String> generateFilterSubstitutions(MetadataUtils.TableMetadata metadata,
                                                          String schema, String tableName, String suffix,
                                                          String filterPrefix) {
        Map<String, String> substitutions = new HashMap<>();
        substitutions.put("FUNCTION_IDENTIFIER", PostgresSelectIdentifiers.functionIdentifier(tableName, suffix));
        substitutions.put("TABLE_IDENTIFIER", PostgresSelectIdentifiers.quoteIdentifier(schema)
                + "." + PostgresSelectIdentifiers.quoteIdentifier(tableName));
        StringJoiner columns = new StringJoiner(", ");
        StringJoiner predicates = new StringJoiner(" AND ");
        StringJoiner supplied = new StringJoiner(" OR ");
        for (String column : metadata.getAllColumns()) {
            String identifier = "source_row." + PostgresSelectIdentifiers.quoteIdentifier(column);
            String value = "(params->>" + PostgresSelectIdentifiers.quoteJsonKey(filterPrefix + column) + ")";
            String type = metadata.getColumnTypes().get(column);
            if (type == null || type.isBlank()) {
                throw new IllegalArgumentException("PostgreSQL type is missing for filter " + column);
            }
            columns.add(identifier);
            predicates.add("(" + value + " IS NULL OR " + filterComparison(identifier, value, type) + ")");
            supplied.add(value + " IS NOT NULL");
        }
        if (metadata.getAllColumns().isEmpty()) {
            throw new IllegalArgumentException("At least one column is required for filtered reads");
        }
        substitutions.put("COLUMN_NAMES", columns.toString());
        substitutions.put("FILTER_PREDICATES", predicates.toString());
        substitutions.put("HAS_FILTER", supplied.toString());
        return substitutions;
    }

    private static String filterComparison(String identifier, String value, String metadataType) {
        // Match the existing native equality families; preserve text comparison for other types.
        // SQL cast tokens are constants, never request values or arbitrary metadata strings.
        String castType = switch (metadataType.toLowerCase(Locale.ROOT)) {
            case "int2", "smallint", "smallserial" -> "smallint";
            case "int4", "integer", "serial" -> "integer";
            case "int8", "bigint", "bigserial" -> "bigint";
            case "numeric", "decimal" -> "numeric";
            case "float4", "real" -> "real";
            case "float8", "double precision" -> "double precision";
            case "bool", "boolean" -> "boolean";
            case "uuid" -> "uuid";
            case "date" -> "date";
            case "timestamp", "timestamp without time zone" -> "timestamp without time zone";
            case "timestamptz", "timestamp with time zone" -> "timestamp with time zone";
            case "bpchar", "character", "char" -> "bpchar";
            case "varchar", "character varying", "text" -> "text";
            default -> null;
        };
        if (castType == null) {
            return identifier + "::text = " + value;
        }
        return identifier + " = " + value + "::" + castType;
    }

    public static Map<String, String> generateSubstitutions(String tableName,
                                                            List<String> allColumns,
                                                            List<String> excludeColumns,
                                                            String primaryKey,
                                                            Map<String, String> columnTypes) {
        return generateSubstitutions(tableName, allColumns, excludeColumns,
                List.of(primaryKey), columnTypes);
    }

    public static Map<String, String> generateSubstitutions(String tableName,
                                                            List<String> allColumns,
                                                            List<String> excludeColumns,
                                                            List<String> primaryKeys,
                                                            Map<String, String> columnTypes) {
        if (primaryKeys == null || primaryKeys.isEmpty()) {
            throw new IllegalArgumentException("At least one primary-key field is required");
        }
        Map<String, String> subs = new HashMap<>();
        subs.put("TABLE_NAME", tableName);
        String tableIdentifier = PostgresSelectIdentifiers.quoteIdentifier(tableName);
        subs.put("TABLE_IDENTIFIER", tableIdentifier);
        subs.put(
                "FUNCTION_IDENTIFIER",
                PostgresSelectIdentifiers.functionIdentifier(tableName, "_select_one"));

        StringJoiner colsJoiner = new StringJoiner(", ");
        for (String col : allColumns) {
            if (excludeColumns != null && excludeColumns.contains(col)) {
                continue;
            }
            colsJoiner.add(PostgresSelectIdentifiers.quoteIdentifier(col));
        }
        subs.put("COLUMN_NAMES", colsJoiner.toString());

        StringJoiner predicates = new StringJoiner(" AND ");
        for (String primaryKey : primaryKeys) {
            if (!allColumns.contains(primaryKey)) {
                throw new IllegalArgumentException("Primary key is not a table column: " + primaryKey);
            }
            String pkType = columnTypes.get(primaryKey);
            if (pkType == null || pkType.isBlank()) {
                throw new IllegalArgumentException(
                        "PostgreSQL type is missing for primary key " + primaryKey);
            }
            predicates.add(tableIdentifier + "." + PostgresSelectIdentifiers.quoteIdentifier(primaryKey)
                    + " = (p_data->>" + PostgresSelectIdentifiers.quoteJsonKey(primaryKey)
                    + ")::" + pkType);
        }
        subs.put("WHERE_CLAUSE", predicates.toString());

        return subs;
    }
}
