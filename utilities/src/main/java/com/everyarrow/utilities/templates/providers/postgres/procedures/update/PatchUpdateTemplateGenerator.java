package com.everyarrow.utilities.templates.providers.postgres.procedures.update;

import com.everyarrow.utilities.db.MetadataUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Metadata substitutions for complete-key PATCH generation. */
final class PatchUpdateTemplateGenerator {
    private PatchUpdateTemplateGenerator() { }
    static String generate(MetadataUtils.TableMetadata metadata, String tableName,
                           String deletedColumn, String deletedAtColumn) {
        return generate(metadata, tableName, deletedColumn, deletedAtColumn, List.of());
    }

    static String generate(MetadataUtils.TableMetadata metadata, String tableName,
                           String deletedColumn, String deletedAtColumn,
                           List<com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy> parents) {
        validateDeletionColumns(metadata, deletedColumn, deletedAtColumn);
        List<String> primaryKeys = metadata.getPrimaryKeys();
        if (primaryKeys.isEmpty()) {
            return "";
        }

        String tableIdentifier = quoteIdentifier(tableName);
        Set<String> generatedColumns = metadata.getGeneratedColumns();
        Set<String> identityColumns = metadata.getIdentityColumns();
        List<String> mutableColumns = metadata.getAllColumns().stream()
                .filter(column -> !primaryKeys.contains(column))
                .filter(column -> !generatedColumns.contains(column) && !identityColumns.contains(column))
                .filter(column -> !column.equals(deletedColumn) && !column.equals(deletedAtColumn))
                .toList();
        if (mutableColumns.isEmpty()) {
            return "";
        }
        String assignments = mutableColumns.stream()
                .map(column -> quoteIdentifier(column) + " = CASE WHEN patch.changes ? '"
                        + escapeSqlLiteral(column) + "' THEN (patch.row_data)." + quoteIdentifier(column)
                        + " ELSE target." + quoteIdentifier(column) + " END")
                .collect(Collectors.joining(",\n       "));
        String keyMatch = primaryKeys.stream()
                .map(key -> "target." + quoteIdentifier(key) + " = (patch.row_data)." + quoteIdentifier(key))
                .collect(Collectors.joining(" AND "));
        String missingKey = missingPrimaryKeyPredicate(metadata, "supplied.value");
        List<String> allowedColumns = new ArrayList<>(primaryKeys);
        allowedColumns.addAll(mutableColumns);
        String allowedKeys = allowedColumns.stream()
                .map(column -> "'" + escapeSqlLiteral(column) + "'")
                .collect(Collectors.joining(", "));

        return TemplatePatchUpdate.SQL.formatted(
                quoteIdentifier((tableName + "_update").toLowerCase(java.util.Locale.ROOT)),
                missingKey,
                allowedKeys,
                deletedColumn == null ? "" : TemplatePatchUpdate.CHECK_ACTIVE_TARGETS.formatted(
                        quoteIdentifier(deletedColumn), tableIdentifier, tableIdentifier, keyMatch,
                        primaryKeys.stream().map(key -> "target." + quoteIdentifier(key)).collect(Collectors.joining(", "))),
                tableIdentifier,
                tableIdentifier,
                assignments,
                keyMatch,
                com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy.checks(tableName, parents));
    }

    private static void validateDeletionColumns(MetadataUtils.TableMetadata metadata, String flagName, String dateName) {
        if (flagName == null && dateName == null) return;
        new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(flagName, dateName).validate(metadata);
    }
    private static String missingPrimaryKeyPredicate(MetadataUtils.TableMetadata metadata, String input) {
        return metadata.getPrimaryKeys().stream()
                .map(key -> input + "->>'" + escapeSqlLiteral(key) + "' IS NULL")
                .collect(Collectors.joining(" OR "));
    }

    private static String quoteIdentifier(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("PostgreSQL identifier is required");
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static String escapeSqlLiteral(String value) {
        return value.replace("'", "''");
    }
}
