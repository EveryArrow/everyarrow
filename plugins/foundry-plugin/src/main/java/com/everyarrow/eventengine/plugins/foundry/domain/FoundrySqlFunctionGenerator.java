package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.MetadataUtils;
import com.everyarrow.utilities.templates.TemplateProcessor;
import com.everyarrow.utilities.templates.exceptions.TemplateProcessingException;
import com.everyarrow.utilities.templates.providers.postgres.procedures.insert.InsertProvider;
import com.everyarrow.utilities.templates.providers.postgres.procedures.select.SelectProvider;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Savepoint;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.regex.Pattern;

public final class FoundrySqlFunctionGenerator {
    private static final Logger logger = LoggerFactory.getLogger(FoundrySqlFunctionGenerator.class);
    private static final List<String> DEFAULT_FUNCTIONS = List.of(
            "insert",
            "update",
            "select_one",
            "select_all",
            "select_by_fk");
    private static final Set<String> KNOWN_FUNCTIONS = Set.of(
            "insert",
            "update",
            "update_list",
            "upsert",
            "delete",
            "hard_delete",
            "select_one",
            "select_all",
            "select_by_fk",
            "select_many",
            "count",
            "count_by_fk",
            "exists");
    private static final Set<String> PRIMARY_KEY_FUNCTIONS = Set.of(
            "update", "update_list", "upsert", "delete", "hard_delete", "select_one", "select_many", "exists");
    private static final Set<String> FOREIGN_KEY_FUNCTIONS = Set.of("select_by_fk", "count_by_fk");
    private static final Set<String> READ_ONLY_FUNCTIONS = Set.of("select_all", "count");
    private static final Pattern SIMPLE_IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private FoundrySqlFunctionGenerator() {
    }

    public static Set<String> supportedFunctions() {
        return KNOWN_FUNCTIONS;
    }

    public static Map<String, JsonObject> generateForTables(Connection connection,
                                                            String schema,
                                                            List<String> tableNames,
                                                            Path outputDir,
                                                            Map<String, List<String>> tableFunctionsMap) throws Exception {
        Map<String, FoundryTableConfiguration.TableOptions> options = new LinkedHashMap<>();
        tableFunctionsMap.forEach((table, functions) -> options.put(table,
                new FoundryTableConfiguration.TableOptions(normalizeRequestedFunctions(functions), null)));
        return generateConfiguredTables(connection, schema, tableNames, outputDir, options);
    }

    public static Map<String, JsonObject> generateConfiguredTables(Connection connection,
            String schema, List<String> tableNames, Path outputDir,
            Map<String, FoundryTableConfiguration.TableOptions> tableOptions) throws Exception {
        validateIdentifier(defaultSchema(schema), "schema");
        Files.createDirectories(outputDir);
        Map<String, JsonObject> requestSchemas = new LinkedHashMap<>();

        boolean ownsTransaction = connection.getAutoCommit();
        Savepoint savepoint = null;
        if (ownsTransaction) {
            connection.setAutoCommit(false);
        } else {
            savepoint = connection.setSavepoint("foundry_function_generation");
        }

        Exception generationFailure = null;
        boolean transactionResolved = false;
        try {
            for (String tableName : tableNames) {
                validateIdentifier(tableName, "table");
                var options = tableOptions.getOrDefault(defaultSchema(schema) + "." + tableName, tableOptions.get(tableName));
                List<String> requestedFunctions = normalizeRequestedFunctions(options == null ? null : options.functions());
                GeneratedTableFunctions generated =
                        generateTableFunctions(connection, schema, tableName, requestedFunctions,
                                options == null ? null : options.softDelete(), tableOptions);
                String sql = generated.sql();
                if (sql.isBlank()) {
                    logger.warn("No SQL functions were generated for table '{}' in schema '{}'", tableName, schema);
                    continue;
                }
                validateResolvedSql(sql, schema, tableName);
                for (String functionKey : generated.requestSchemas().keySet()) {
                    if (requestSchemas.containsKey(functionKey)) {
                        throw new IllegalArgumentException("Generated function names collide after PostgreSQL identifier normalization: "
                                + functionKey);
                    }
                }

                Files.writeString(outputDir.resolve(sanitizeFileSegment(tableName) + ".sql"), sql + System.lineSeparator(), StandardCharsets.UTF_8);
                executeFunctions(connection, sql);
                requestSchemas.putAll(generated.requestSchemas());
            }
            if (ownsTransaction) {
                connection.commit();
            } else {
                connection.releaseSavepoint(savepoint);
            }
            transactionResolved = true;
        } catch (Exception failure) {
            generationFailure = failure;
            try {
                if (ownsTransaction) {
                    connection.rollback();
                } else {
                    connection.rollback(savepoint);
                }
                transactionResolved = true;
            } catch (Exception rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        } finally {
            // Enabling auto-commit after a failed rollback could commit unresolved work.
            if (ownsTransaction && transactionResolved) {
                try {
                    connection.setAutoCommit(true);
                } catch (Exception resetFailure) {
                    if (generationFailure == null) {
                        throw resetFailure;
                    }
                    generationFailure.addSuppressed(resetFailure);
                }
            }
        }
        return Map.copyOf(requestSchemas);
    }

    static List<String> normalizeRequestedFunctions(List<String> requestedFunctions) {
        if (requestedFunctions == null) {
            return DEFAULT_FUNCTIONS;
        }

        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String function : requestedFunctions) {
            if (function == null || function.isBlank()) {
                continue;
            }

            String normalizedName = function.trim().toLowerCase(Locale.ROOT);
            if (!KNOWN_FUNCTIONS.contains(normalizedName)) {
                throw new IllegalArgumentException("Unsupported Foundry function type: " + function);
            }
            normalized.add(normalizedName);
        }
        if (normalized.contains("delete") && normalized.contains("hard_delete")) {
            throw new IllegalArgumentException("Choose either Soft Delete or Hard Delete for a table, not both.");
        }
        return List.copyOf(normalized);
    }

    private static GeneratedTableFunctions generateTableFunctions(Connection connection,
                                                                  String schema,
                                                                  String tableName,
                                                                  List<String> requestedFunctions,
                                                                  FoundryTableConfiguration.SoftDeleteColumns softDelete,
                                                                  Map<String, FoundryTableConfiguration.TableOptions> tableOptions) throws Exception {
        MetadataUtils.TableMetadata metadata = MetadataUtils.getTableMetadata(connection, schema, tableName);
        if (softDelete != null) {
            softDelete.validate(metadata);
            if (!Set.of("delete", "insert", "update", "update_list", "upsert", "select_one", "select_many", "select_all", "select_by_fk", "count_by_fk", "count", "exists").containsAll(requestedFunctions)) {
                throw new IllegalArgumentException("Configured soft-delete policy is not yet supported by every requested action.");
            }
        }
        boolean readOnly = isView(connection.getMetaData(), schema, tableName);
        validateTableMetadata(metadata, tableName, readOnly);
        List<String> supportedFunctions =
                supportedFunctions(connection, schema, tableName, metadata, requestedFunctions);
        List<List<String>> foreignKeys = foreignKeyGroups(connection, schema, tableName);
        StringBuilder combinedFunctions = new StringBuilder();
        List<String> generatedFunctions = new ArrayList<>();

        for (String function : supportedFunctions) {
            String functionSql = switch (function) {
                case "insert" -> InsertProvider.generateWithParents(metadata, tableName,
                        softDelete == null ? null : new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(
                                softDelete.deletedColumn(), softDelete.deletedAtColumn()),
                        parentPolicies(connection, schema, tableName, tableOptions));
                case "update" -> com.everyarrow.utilities.templates.providers.postgres.procedures.update.UpdateProvider
                        .generatePatchWithParents(metadata, tableName,
                                softDelete == null ? null : new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(
                                        softDelete.deletedColumn(), softDelete.deletedAtColumn()),
                                parentPolicies(connection, schema, tableName, tableOptions));
                case "update_list" -> com.everyarrow.utilities.templates.providers.postgres.procedures.update.UpdateListProvider
                        .generate(metadata, tableName, softDelete == null ? null
                                : new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(
                                        softDelete.deletedColumn(), softDelete.deletedAtColumn()),
                                parentPolicies(connection, schema, tableName, tableOptions));
                case "upsert" -> com.everyarrow.utilities.templates.providers.postgres.procedures.upsert.UpsertProvider
                        .generate(metadata, tableName, softDelete == null ? null : softDelete.deletedColumn(),
                                softDelete == null ? null : softDelete.deletedAtColumn(),
                                parentPolicies(connection, schema, tableName, tableOptions));
                case "delete" -> softDelete == null ? generateDelete(metadata, tableName)
                        : generateConfiguredDelete(connection, schema, tableName, metadata, softDelete, tableOptions);
                case "hard_delete" -> generateHardDelete(metadata, tableName);
                case "select_one" -> softDelete == null ? generateSelectOne(metadata, tableName)
                        : SelectProvider.generateSelectOne(metadata, tableName, List.of(), softDelete.deletedColumn());
                case "select_all" -> SelectProvider.generateSelectPage(metadata, schema, tableName,
                        softDelete == null ? null : softDelete.deletedColumn());
                case "select_by_fk" -> generateSelectByForeignKeys(metadata, connection, schema, tableName,
                        softDelete == null ? null : softDelete.deletedColumn());
                case "select_many" -> com.everyarrow.utilities.templates.providers.postgres.procedures.select.SelectManyProvider
                        .generate(metadata, tableName, softDelete == null ? null
                                : new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(
                                        softDelete.deletedColumn(), softDelete.deletedAtColumn()));
                case "count" -> SelectProvider.generateCount(metadata, schema, tableName, "filter.",
                        softDelete == null ? null : softDelete.deletedColumn());
                case "count_by_fk" -> generateCountByForeignKeys(metadata, connection, schema, tableName,
                        softDelete == null ? null : softDelete.deletedColumn());
                case "exists" -> SelectProvider.generateExists(metadata, schema, tableName, "filter.",
                        softDelete == null ? null : softDelete.deletedColumn());
                default -> throw new IllegalStateException("Unhandled canonical Foundry function type: " + function);
            };
            if (!functionSql.isBlank()) {
                appendSection(combinedFunctions, functionSql);
                generatedFunctions.add(function);
            }
        }

        String sql = applyFunctionSearchPath(combinedFunctions.toString().trim(), schema);
        Map<String, JsonObject> requestSchemas = FoundryRequestSchemaGenerator.generateGrouped(
                defaultSchema(schema), tableName, metadata, generatedFunctions, foreignKeys, softDelete);
        return new GeneratedTableFunctions(sql, requestSchemas);
    }

    private record GeneratedTableFunctions(String sql, Map<String, JsonObject> requestSchemas) {
    }

    private static List<String> supportedFunctions(Connection connection,
                                                   String schema,
                                                   String tableName,
                                                   MetadataUtils.TableMetadata metadata,
                                                   List<String> requestedFunctions) throws SQLException {
        boolean hasPrimaryKey = !metadata.getPrimaryKeys().isEmpty();
        boolean hasForeignKey = !MetadataUtils.getForeignKeys(connection, schema, tableName).isEmpty();
        boolean readOnly = isView(connection.getMetaData(), schema, tableName);

        List<String> supported = requestedFunctions.stream()
                .filter(function -> !readOnly || READ_ONLY_FUNCTIONS.contains(function))
                .filter(function -> hasPrimaryKey || !PRIMARY_KEY_FUNCTIONS.contains(function))
                .filter(function -> hasForeignKey || !FOREIGN_KEY_FUNCTIONS.contains(function))
                .toList();
        if (supported.size() != requestedFunctions.size()) {
            logger.warn(
                    "Skipping unsupported functions for '{}.{}' (primaryKey={}, foreignKey={}, readOnly={}): requested={}, supported={}",
                    schema, tableName, hasPrimaryKey, hasForeignKey, readOnly, requestedFunctions, supported);
        }
        return supported;
    }

    private static boolean isView(DatabaseMetaData metadata, String schema, String tableName) throws SQLException {
        try (ResultSet resultSet = metadata.getTables(null, schema, tableName, null)) {
            while (resultSet.next()) {
                String type = resultSet.getString("TABLE_TYPE");
                if ("VIEW".equalsIgnoreCase(type) || "MATERIALIZED VIEW".equalsIgnoreCase(type)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void appendSection(StringBuilder target, String section) {
        if (section == null || section.isBlank()) {
            return;
        }
        if (!target.isEmpty()) {
            target.append("\n\n");
        }
      target.append(normalizeGeneratedSql(section).strip());
    }

   private static String normalizeGeneratedSql(String sql) {
      if (sql == null || sql.isBlank()) {
         return sql;
      }

      return sql
            .replaceAll("(?i)\\bbigserial\\b", "bigint")
            .replaceAll("(?i)\\bsmallserial\\b", "smallint")
            .replaceAll("(?i)\\bserial\\b", "integer");
   }

    private static String generateInsert(Connection connection, String schema, String tableName)
            throws TemplateProcessingException {
        String templateText = com.everyarrow.utilities.templates.providers.postgres.procedures.insert.Template.getTemplate();
        InsertProvider provider = new InsertProvider(templateText, connection, schema, tableName);
        TemplateProcessor template = provider.getTemplate();
        return template.resolve();
    }

    static String generateUpdate(MetadataUtils.TableMetadata metadata, String tableName) {
        return com.everyarrow.utilities.templates.providers.postgres.procedures.update.UpdateProvider
                .generatePatch(metadata, tableName);
    }
    public static String generateUpdateList(MetadataUtils.TableMetadata metadata, String tableName) {
        return com.everyarrow.utilities.templates.providers.postgres.procedures.update.UpdateListProvider.generate(metadata, tableName, null);
    }
    static String preserveCorrelationOnUpdate(String generatedSql, String tableName) {
        if (generatedSql == null || generatedSql.isBlank()) {
            return generatedSql;
        }
        String directAssignment = FoundryDataModelMaterializer.CORRELATION_COLUMN
                + " = x." + FoundryDataModelMaterializer.CORRELATION_COLUMN;
        String preservingAssignment = FoundryDataModelMaterializer.CORRELATION_COLUMN
                + " = COALESCE(x." + FoundryDataModelMaterializer.CORRELATION_COLUMN
                + ", " + tableName + "." + FoundryDataModelMaterializer.CORRELATION_COLUMN + ")";
        return generatedSql.replace(directAssignment, preservingAssignment);
    }

    static String generateDelete(MetadataUtils.TableMetadata metadata, String tableName) {
        throw new IllegalArgumentException("Soft Delete requires explicitly configured deletion flag and date columns for table '"
                + tableName + "'. No physical-delete fallback is permitted.");
    }

    private static List<com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy> parentPolicies(
            Connection connection, String schema, String tableName,
            Map<String, FoundryTableConfiguration.TableOptions> tableOptions) throws SQLException {
        var parents = new ArrayList<com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy>();
        for (var reference : MetadataUtils.getParentReferences(connection, schema, tableName)) {
            var options = tableOptions.get(reference.parentSchema() + "." + reference.parentTable());
            if (options == null && java.util.Objects.equals(defaultSchema(schema), reference.parentSchema())) {
                options = tableOptions.get(reference.parentTable());
            }
            if (options == null || options.softDelete() == null) continue;
            var columns = options.softDelete();
            columns.validate(MetadataUtils.getTableMetadata(connection, reference.parentSchema(), reference.parentTable()));
            parents.add(new com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy(reference,
                    new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(
                            columns.deletedColumn(), columns.deletedAtColumn())));
        }
        return List.copyOf(parents);
    }

    private static String generateConfiguredDelete(Connection connection, String schema, String tableName,
            MetadataUtils.TableMetadata metadata, FoundryTableConfiguration.SoftDeleteColumns policy,
            Map<String, FoundryTableConfiguration.TableOptions> tableOptions) throws SQLException {
        var children = new ArrayList<com.everyarrow.utilities.templates.providers.postgres.procedures.delete.SoftDeleteProvider.ChildReference>();
        for (var reference : MetadataUtils.getChildReferences(connection, schema, tableName)) {
            var childOptions = tableOptions.get(reference.childSchema() + "." + reference.childTable());
            if (childOptions == null && java.util.Objects.equals(defaultSchema(schema), reference.childSchema())) {
                childOptions = tableOptions.get(reference.childTable());
            }
            com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy childPolicy = null;
            if (childOptions != null && childOptions.softDelete() != null) {
                var columns = childOptions.softDelete();
                columns.validate(MetadataUtils.getTableMetadata(connection, reference.childSchema(), reference.childTable()));
                childPolicy = new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(
                        columns.deletedColumn(), columns.deletedAtColumn());
            }
            children.add(new com.everyarrow.utilities.templates.providers.postgres.procedures.delete.SoftDeleteProvider.ChildReference(reference, childPolicy));
        }
        return com.everyarrow.utilities.templates.providers.postgres.procedures.delete.SoftDeleteProvider.generate(metadata, tableName,
                new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(policy.deletedColumn(), policy.deletedAtColumn()), children);
    }
    static String generateSelectOne(MetadataUtils.TableMetadata metadata, String tableName) {
        List<String> primaryKeys = metadata.getPrimaryKeys();
        if (primaryKeys.isEmpty()) {
            logger.warn("Skipping select_one generation for table '{}' because it has no primary key", tableName);
            return "";
        }

        return SelectProvider.generateSelectOne(metadata, tableName, List.of());
    }

    private static List<List<String>> foreignKeyGroups(Connection connection, String schema, String table)
            throws SQLException {
        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (var reference : MetadataUtils.getParentReferences(connection, schema, table)) {
            var columns = reference.columns().stream().map(MetadataUtils.ForeignKeyColumn::childColumn).toList();
            String suffix = String.join("_", columns);
            var previous = groups.putIfAbsent(suffix, columns);
            if (previous != null && !previous.equals(columns)) {
                throw new IllegalArgumentException("Foreign key function name collision on " + table + ": " + suffix);
            }
        }
        return List.copyOf(groups.values());
    }

    private static String generateSelectByForeignKeys(MetadataUtils.TableMetadata metadata,
                                                      Connection connection,
                                                      String schema,
                                                      String tableName, String deletedColumn) throws SQLException {
        StringBuilder functions = new StringBuilder();
        List<List<String>> foreignKeys = foreignKeyGroups(connection, schema, tableName);

        for (List<String> foreignKey : foreignKeys) {
            foreignKey.forEach(column -> validateIdentifier(column, "foreign key"));
            appendSection(functions, SelectProvider.generateSelectByForeignKey(metadata, tableName, foreignKey, deletedColumn));
        }

        return functions.toString();
    }

    static String renderSelectByForeignKey(MetadataUtils.TableMetadata metadata,
                                            String tableName,
                                            String foreignKey) {
        return SelectProvider.generateSelectByForeignKey(metadata, tableName, foreignKey, null);
    }

    static String generateSelectAll(MetadataUtils.TableMetadata metadata, String schema, String tableName) {
        return SelectProvider.generateSelectPage(metadata, defaultSchema(schema), tableName);
    }

    static String generateCount(MetadataUtils.TableMetadata metadata, String schema, String tableName) {
        return SelectProvider.generateCount(metadata, defaultSchema(schema), tableName, "filter.");
    }

    private static String generateCountByForeignKeys(MetadataUtils.TableMetadata metadata,
                                                     Connection connection,
                                                     String schema,
                                                     String tableName, String deletedColumn) throws SQLException {
        StringBuilder functions = new StringBuilder();
        List<List<String>> foreignKeys = foreignKeyGroups(connection, schema, tableName);

        for (List<String> foreignKey : foreignKeys) {
            foreignKey.forEach(column -> validateIdentifier(column, "foreign key"));
            String sql = SelectProvider.generateCountByForeignKey(metadata, tableName, foreignKey, deletedColumn);
            appendSection(functions, sql);
        }

        return functions.toString();
    }

    static String generateExists(MetadataUtils.TableMetadata metadata, String schema, String tableName) {
        return SelectProvider.generateExists(metadata, defaultSchema(schema), tableName, "filter.");
    }

    static String generateHardDelete(MetadataUtils.TableMetadata metadata, String tableName) {
        List<String> primaryKeys = metadata.getPrimaryKeys();
        if (primaryKeys.isEmpty()) {
            logger.warn("Skipping hard_delete generation for table '{}' because it has no primary key", tableName);
            return "";
        }

        return """
                CREATE OR REPLACE FUNCTION %s_hard_delete(p_data JSON)
                   RETURNS JSON AS $$
                BEGIN
                   %s

                   DELETE FROM %s
                   WHERE %s;

                   RETURN json_build_object('status', 'success', 'message', 'Record hard-deleted successfully');
                END;
                $$ LANGUAGE plpgsql;
                """.formatted(tableName, primaryKeyValidation(metadata, "p_data"), quoteIdentifier(tableName),
                        primaryKeyPredicate(metadata, quoteIdentifier(tableName), "p_data"));
    }

    private static String primaryKeyPredicate(MetadataUtils.TableMetadata metadata,
                                               String tableIdentifier,
                                               String input) {
        return metadata.getPrimaryKeys().stream()
                .map(key -> tableIdentifier + "." + quoteIdentifier(key)
                        + " = (" + input + "->>'" + escapeSqlLiteral(key) + "')::"
                        + metadata.getColumnTypes().get(key))
                .collect(Collectors.joining(" AND "));
    }

    private static String missingPrimaryKeyPredicate(MetadataUtils.TableMetadata metadata, String input) {
        return metadata.getPrimaryKeys().stream()
                .map(key -> input + "->>'" + escapeSqlLiteral(key) + "' IS NULL")
                .collect(Collectors.joining(" OR "));
    }

    private static String primaryKeyValidation(MetadataUtils.TableMetadata metadata, String input) {
        return """
                IF json_typeof(%s) IS DISTINCT FROM 'object' OR %s THEN
                   RAISE EXCEPTION USING ERRCODE = '22023',
                      MESSAGE = 'Input requires all non-null primary-key fields.';
                END IF;
                """.formatted(input, missingPrimaryKeyPredicate(metadata, input)).strip();
    }

    private static String generateUpsert(MetadataUtils.TableMetadata metadata, String tableName) {
        return com.everyarrow.utilities.templates.providers.postgres.procedures.upsert.UpsertProvider.generate(metadata, tableName);
    }
    private static void executeFunctions(Connection connection, String sqlFunctions) throws IOException {
      for (String functionSql : splitFunctionStatements(sqlFunctions)) {
         try (Statement statement = connection.createStatement()) {
            statement.execute(functionSql);
         } catch (SQLException e) {
            throw new IOException("Error executing generated SQL functions: " + e.getMessage(), e);
         }
        }
    }

    static void validateResolvedSql(String sql, String schema, String tableName) {
        if (sql != null && sql.contains("@x:")) {
            throw new IllegalStateException(
                    "Foundry generated unresolved SQL template markers for "
                            + defaultSchema(schema) + "." + tableName + ".");
        }
    }

   private static List<String> splitFunctionStatements(String sqlFunctions) {
      if (sqlFunctions == null || sqlFunctions.isBlank()) {
         return List.of();
      }

      String[] segments = sqlFunctions.split("(?=CREATE OR REPLACE FUNCTION\\s)");
      List<String> statements = new ArrayList<>();
      for (String segment : segments) {
         String trimmed = segment.strip();
         if (!trimmed.isBlank()) {
            statements.add(trimmed);
         }
      }
      return statements;
   }

    private static String escapeSqlLiteral(String value) {
        return value.replace("'", "''");
    }

   private static String applyFunctionSearchPath(String sql, String schema) {
      if (sql == null || sql.isBlank()) {
         return sql;
      }

      return sql.replace(
         "$$ LANGUAGE plpgsql;",
         "$$ LANGUAGE plpgsql SECURITY INVOKER SET search_path TO pg_catalog, "
                 + quoteIdentifier(defaultSchema(schema)) + ", public, pg_temp;");
   }

   private static String quoteIdentifier(String value) {
      return "\"" + value.replace("\"", "\"\"") + "\"";
   }

    public static void validateIdentifier(String value, String role) {
        if (value == null || !SIMPLE_IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid Foundry SQL " + role + " identifier: " + value);
        }
    }

    private static void validateTableMetadata(MetadataUtils.TableMetadata metadata,
                                              String tableName,
                                              boolean quotedReadOnlyColumns) {
        for (String column : metadata.getAllColumns()) {
            if (quotedReadOnlyColumns) {
                validateQuotedIdentifier(column, "column for view " + tableName);
            } else {
                validateIdentifier(column, "column for table " + tableName);
            }
        }
        for (String primaryKey : metadata.getPrimaryKeys()) {
            validateIdentifier(primaryKey, "primary key for table " + tableName);
        }
    }

    private static void validateQuotedIdentifier(String value, String role) {
        if (value == null || value.isBlank() || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid Foundry SQL " + role + " identifier: " + value);
        }
    }

    private static String sanitizeFileSegment(String value) {
        String normalized = value == null ? "generated" : value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-");
        normalized = normalized.replaceAll("-+", "-").replaceAll("^-+|-+$", "");
        return normalized.isBlank() ? "generated" : normalized;
    }

    private static String defaultSchema(String schema) {
        return schema == null || schema.isBlank() ? "public" : schema;
    }
}
