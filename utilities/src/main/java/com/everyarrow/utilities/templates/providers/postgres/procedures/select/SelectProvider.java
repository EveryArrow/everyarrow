/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

import com.everyarrow.utilities.templates.PromptProvider;

import com.everyarrow.utilities.templates.TemplateProcessor;
import com.everyarrow.utilities.templates.exceptions.TemplateProcessingException;
import com.everyarrow.utilities.templates.providers.TemplateProvider;
import com.everyarrow.utilities.db.MetadataUtils;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SelectProvider extends TemplateProvider {

    /**
     * selectType: "single" for PK-based select, "multi" for FK-based select.
     */
    public SelectProvider(String selectType, PromptProvider promptProvider,
                          Connection conn, String schema, String tableName, List<String> excludeColumns)
            throws TemplateProcessingException {
        super(generateCombinedTemplate(selectType, conn, schema, tableName, excludeColumns),
                generateScalars(selectType, conn, schema, tableName, excludeColumns),
                getDefaultLists(), getDefaultPrompts(promptProvider));
    }

    public SelectProvider(String selectType,
                          Connection conn, String schema, String tableName, List<String> excludeColumns)
            throws TemplateProcessingException {
        this(selectType, null, conn, schema, tableName, excludeColumns);
    }

    private static String generateCombinedTemplate(String selectType, Connection conn, String schema, String tableName, List<String> excludeColumns)
            throws TemplateProcessingException {
        try {
            MetadataUtils.TableMetadata metadata = MetadataUtils.getTableMetadata(conn, schema, tableName);
            if ("single".equalsIgnoreCase(selectType)) {
                // Single record select by primary key.
                List<String> pkColumns = metadata.getPrimaryKeys();
                if (pkColumns.isEmpty()) {
                    throw new TemplateProcessingException("No primary key found for table " + tableName);
                }
                return generateSelectOne(metadata, tableName, excludeColumns);
            } else if ("multi".equalsIgnoreCase(selectType)) {
                // Multi-select by foreign key.
                List<String> fkColumns = MetadataUtils.getForeignKeys(conn, schema, tableName);
                if (fkColumns.isEmpty()) {
                    throw new TemplateProcessingException("No foreign keys found for table " + tableName);
                }
                // Prioritize: application_id, customer_id, then others.
                List<String> selectedFks = new ArrayList<>();
                if (fkColumns.contains("application_id")) {
                    selectedFks.add("application_id");
                }
                if (fkColumns.contains("customer_id")) {
                    selectedFks.add("customer_id");
                }
                for (String fk : fkColumns) {
                    if (!fk.equalsIgnoreCase("application_id") && !fk.equalsIgnoreCase("customer_id")) {
                        selectedFks.add(fk);
                    }
                }
                // Build SELECT columns list.
                String selectColumns = quotedColumns(metadata.getAllColumns(), excludeColumns);
                String baseTemplate = TemplateSelectByMany.getTemplate();
                StringBuilder combined = new StringBuilder();
                for (String fk : selectedFks) {
                    String fkType = metadata.getColumnTypes().get(fk);
                    if (fkType == null || fkType.isBlank()) {
                        throw new TemplateProcessingException(
                                "No PostgreSQL type found for foreign key " + fk);
                    }
                    Map<String, String> subs = new HashMap<>();
                    subs.put(
                            "FUNCTION_IDENTIFIER",
                            PostgresSelectIdentifiers.functionIdentifier(
                                    tableName,
                                    "_select_by_" + fk));
                    subs.put(
                            "TABLE_IDENTIFIER",
                            PostgresSelectIdentifiers.quoteIdentifier(tableName));
                    subs.put(
                            "FK_IDENTIFIER",
                            PostgresSelectIdentifiers.quoteIdentifier(fk));
                    subs.put("FK_TYPE", fkType);
                    subs.put("COLUMN_NAMES", selectColumns);
                    combined.append(applySubstitutions(baseTemplate, subs)).append("\n\n");
                }
                return combined.toString();
            } else {
                throw new TemplateProcessingException("Invalid select type: " + selectType);
            }
        } catch (SQLException e) {
            throw new TemplateProcessingException("Error generating combined template", e);
        }
    }

    /** Uses an already captured metadata snapshot without rediscovering the table. */
    public static String generateSelectPage(MetadataUtils.TableMetadata metadata, String schema, String tableName) {
        return generateSelectPage(metadata, schema, tableName, null);
    }

    public static String generateSelectPage(MetadataUtils.TableMetadata metadata, String schema, String tableName,
                                            String deletedColumn) {
        Map<String, String> substitutions = SelectTemplateParameterGenerator.generateFilterSubstitutions(
                metadata, schema, tableName, "_select_all_with_filters", "filter.");
        applyActiveRowPolicy(substitutions, metadata, deletedColumn);
        List<String> keys = new ArrayList<>(List.of("'page'", "'page_size'"));
        for (String column : metadata.getAllColumns()) {
            keys.add(PostgresSelectIdentifiers.quoteJsonKey("filter." + column));
        }
        substitutions.put("ALLOWED_KEYS", String.join(", ", keys));
        substitutions.put("REQUIRED_KEYS", "");
        applyPageOrder(substitutions, metadata);
        return applySubstitutions(TemplateSelectPage.getTemplate(), substitutions);
    }

    private static void applyPageOrder(Map<String, String> substitutions, MetadataUtils.TableMetadata metadata) {
        boolean hasKey = !metadata.getPrimaryKeys().isEmpty();
        List<String> orderColumns = hasKey ? metadata.getPrimaryKeys() : metadata.getAllColumns();
        List<String> pageOrder = new ArrayList<>();
        List<String> resultOrder = new ArrayList<>();
        for (String column : orderColumns) {
            String identifier = PostgresSelectIdentifiers.quoteIdentifier(column);
            String cast = hasKey ? "" : "::text";
            pageOrder.add("filtered." + identifier + cast);
            resultOrder.add("page_rows." + identifier + cast);
        }
        substitutions.put("PAGE_ORDER", String.join(", ", pageOrder));
        substitutions.put("RESULT_ORDER", String.join(", ", resultOrder));
    }

    /** Uses an already captured metadata snapshot without rediscovering the table. */
    public static String generateSelectAll(MetadataUtils.TableMetadata metadata, String schema, String tableName) {
        return applySubstitutions(TemplateFilteredRead.selectAll(),
                SelectTemplateParameterGenerator.generateFilterSubstitutions(
                        metadata, schema, tableName, "_select_all_with_filters"));
    }

    public static String generateCount(MetadataUtils.TableMetadata metadata, String schema, String tableName) {
        return generateCount(metadata, schema, tableName, "");
    }

    public static String generateCount(MetadataUtils.TableMetadata metadata, String schema, String tableName, String filterPrefix) {
        return generateCount(metadata, schema, tableName, filterPrefix, null);
    }

    public static String generateCount(MetadataUtils.TableMetadata metadata, String schema, String tableName,
                                       String filterPrefix, String deletedColumn) {
        var substitutions = SelectTemplateParameterGenerator.generateFilterSubstitutions(metadata, schema, tableName, "_count", filterPrefix);
        applyActiveRowPolicy(substitutions, metadata, deletedColumn);
        return applySubstitutions(TemplateFilteredRead.count(), substitutions);
    }

    public static String generateExists(MetadataUtils.TableMetadata metadata, String schema, String tableName) {
        return generateExists(metadata, schema, tableName, "");
    }

    public static String generateExists(MetadataUtils.TableMetadata metadata, String schema, String tableName, String filterPrefix) {
        return generateExists(metadata, schema, tableName, filterPrefix, null);
    }

    public static String generateExists(MetadataUtils.TableMetadata metadata, String schema, String tableName,
                                        String filterPrefix, String deletedColumn) {
        var substitutions = SelectTemplateParameterGenerator.generateFilterSubstitutions(metadata, schema, tableName, "_exists", filterPrefix);
        applyActiveRowPolicy(substitutions, metadata, deletedColumn);
        return applySubstitutions(TemplateFilteredRead.exists(), substitutions);
    }

    private static void applyActiveRowPolicy(Map<String, String> substitutions,
                                             MetadataUtils.TableMetadata metadata, String deletedColumn) {
        applyActiveRowPolicy(substitutions, metadata, deletedColumn, "FILTER_PREDICATES", "source_row");
    }

    private static void applyActiveRowPolicy(Map<String, String> substitutions,
                                             MetadataUtils.TableMetadata metadata, String deletedColumn,
                                             String predicateKey, String tableIdentifier) {
        if (deletedColumn == null) return;
        var column = metadata.getColumnsByName().get(deletedColumn);
        if (column == null || column.getTypeName() == null || !Boolean.FALSE.equals(column.getNullable())
                || !(column.getTypeName().equalsIgnoreCase("bool") || column.getTypeName().equalsIgnoreCase("boolean"))) {
            throw new IllegalArgumentException("Deleted column must be an existing NOT NULL boolean.");
        }
        substitutions.put(predicateKey, "(" + substitutions.get(predicateKey)
                + ") AND " + tableIdentifier + "." + PostgresSelectIdentifiers.quoteIdentifier(deletedColumn) + " = false");
    }

    /** Uses an already captured metadata snapshot without rediscovering the table. */
    public static String generateSelectOne(MetadataUtils.TableMetadata metadata,
                                           String tableName, List<String> excludeColumns) {
        return generateSelectOne(metadata, tableName, excludeColumns, null);
    }

    public static String generateSelectOne(MetadataUtils.TableMetadata metadata,
                                           String tableName, List<String> excludeColumns, String deletedColumn) {
        var substitutions = SelectTemplateParameterGenerator.generateSubstitutions(
                        tableName, metadata.getAllColumns(), excludeColumns,
                        metadata.getPrimaryKeys(), metadata.getColumnTypes());
        applyActiveRowPolicy(substitutions, metadata, deletedColumn, "WHERE_CLAUSE",
                PostgresSelectIdentifiers.quoteIdentifier(tableName));
        return applySubstitutions(TemplateSelectOne.getTemplate(metadata.getPrimaryKeys()), substitutions);
    }

    public static String generateSelectByForeignKey(MetadataUtils.TableMetadata metadata,
            String tableName, String foreignKey, String deletedColumn) {
        return generateSelectByForeignKey(metadata, tableName, List.of(foreignKey), deletedColumn);
    }

    public static String generateSelectByForeignKey(MetadataUtils.TableMetadata metadata,
            String tableName, List<String> foreignKeys, String deletedColumn) {
        return foreignKeyRead(metadata, tableName, foreignKeys, deletedColumn, false);
    }

    public static String generateCountByForeignKey(MetadataUtils.TableMetadata metadata,
            String tableName, String foreignKey, String deletedColumn) {
        return generateCountByForeignKey(metadata, tableName, List.of(foreignKey), deletedColumn);
    }

    public static String generateCountByForeignKey(MetadataUtils.TableMetadata metadata,
            String tableName, List<String> foreignKeys, String deletedColumn) {
        return foreignKeyRead(metadata, tableName, foreignKeys, deletedColumn, true);
    }

    private static String foreignKeyRead(MetadataUtils.TableMetadata metadata, String tableName,
            List<String> foreignKeys, String deletedColumn, boolean count) {
        if (foreignKeys.isEmpty()) throw new IllegalArgumentException("Foreign key columns are required.");
        var substitutions = new HashMap<String, String>();
        String table = PostgresSelectIdentifiers.quoteIdentifier(tableName);
        String rowAlias = count ? table : "source_row";
        var predicates = new java.util.StringJoiner(" AND ");
        var required = new StringBuilder();
        for (String column : foreignKeys) {
            String type = metadata.getColumnTypes().get(column);
            if (!metadata.getAllColumns().contains(column) || type == null || type.isBlank()) {
                throw new IllegalArgumentException("Missing PostgreSQL metadata for foreign key " + column);
            }
            String key = PostgresSelectIdentifiers.quoteJsonKey(count ? column : "filter." + column);
            predicates.add(rowAlias + "." + PostgresSelectIdentifiers.quoteIdentifier(column)
                    + " = (params->>" + key + ")::" + type);
            required.append("IF params->>").append(key)
                    .append(" IS NULL THEN RAISE EXCEPTION 'Foreign key field is required: %', ")
                    .append(key).append(" USING ERRCODE='22023'; END IF;\n");
        }
        substitutions.put("TABLE_IDENTIFIER", table);
        substitutions.put("FUNCTION_IDENTIFIER", PostgresSelectIdentifiers.functionIdentifier(tableName,
                (count ? "_count_by_" : "_select_by_") + String.join("_", foreignKeys)));
        substitutions.put("FK_PREDICATE", predicates.toString());
        substitutions.put("REQUIRED_KEYS", required.toString());
        substitutions.put("COLUMN_NAMES", quotedColumns(metadata.getAllColumns(), List.of()));
        substitutions.put("ACTIVE_PREDICATE", "TRUE");
        applyActiveRowPolicy(substitutions, metadata, deletedColumn, "ACTIVE_PREDICATE", rowAlias);
        if (!count) {
            List<String> allowed = new ArrayList<>(List.of("'page'", "'page_size'"));
            for (String key : foreignKeys) allowed.add(PostgresSelectIdentifiers.quoteJsonKey("filter." + key));
            substitutions.put("ALLOWED_KEYS", String.join(", ", allowed));
            substitutions.put("FILTER_PREDICATES", predicates + " AND " + substitutions.get("ACTIVE_PREDICATE"));
            applyPageOrder(substitutions, metadata);
            return applySubstitutions(TemplateSelectPage.getTemplate(), substitutions);
        }
        return applySubstitutions(TemplateForeignKeyRead.getTemplate(count), substitutions);
    }

    private static String quotedColumns(List<String> allColumns, List<String> excludeColumns) {
        java.util.StringJoiner columns = new java.util.StringJoiner(", ");
        for (String column : allColumns) {
            if (excludeColumns == null || !excludeColumns.contains(column)) {
                columns.add(PostgresSelectIdentifiers.quoteIdentifier(column));
            }
        }
        return columns.toString();
    }

    private static String applySubstitutions(String template, Map<String, String> substitutions) {
        String result = template;
        for (Map.Entry<String, String> entry : substitutions.entrySet()) {
            result = result.replace(
                    "@x:scalar(text=" + entry.getKey() + ")",
                    entry.getValue());
        }
        return result;
    }

    private static Map<String, String> generateScalars(String selectType, Connection conn, String schema, String tableName, List<String> excludeColumns)
            throws TemplateProcessingException {
        // All substitutions are done in the template generation.
        return new HashMap<>();
    }

    private static Map<String, List<String>> getDefaultLists() {
        return new HashMap<>();
    }

    private static Map<String, PromptProvider> getDefaultPrompts(PromptProvider promptProvider) {
        Map<String, PromptProvider> prompts = new HashMap<>();
        if (promptProvider != null) {
            prompts.put("dynamicContent", promptProvider);
        }
        return prompts;
    }

    @Override
    public TemplateProcessor getTemplate() throws TemplateProcessingException {
        TemplateProcessor.Builder builder = new TemplateProcessor.Builder();
        builder.addText(templateText);
        builder.addScalars(scalars);
        for (Map.Entry<String, List<String>> entry : lists.entrySet()) {
            builder.addList(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, PromptProvider> entry : prompts.entrySet()) {
            builder.addPrompt(entry.getKey(), entry.getValue());
        }
        return builder.build();
    }
}
