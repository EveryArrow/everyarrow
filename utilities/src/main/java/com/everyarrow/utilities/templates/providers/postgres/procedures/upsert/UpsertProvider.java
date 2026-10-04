package com.everyarrow.utilities.templates.providers.postgres.procedures.upsert;

import com.everyarrow.utilities.db.MetadataUtils;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Deterministic complete-key insert-or-PATCH SQL from database metadata. */
public final class UpsertProvider {
    private UpsertProvider() { }

    public static String generate(MetadataUtils.TableMetadata metadata, String tableName) {
        return generate(metadata, tableName, null, null);
    }

    public static String generate(MetadataUtils.TableMetadata metadata, String tableName,
                                  String deletedColumn, String deletedAtColumn) {
        return generate(metadata, tableName, deletedColumn, deletedAtColumn, List.of());
    }

    public static String generate(MetadataUtils.TableMetadata metadata, String tableName,
                                  String deletedColumn, String deletedAtColumn,
                                  List<com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy> parents) {
        if (deletedColumn != null || deletedAtColumn != null) {
            new com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy(deletedColumn, deletedAtColumn).validate(metadata);
        }
        List<String> keys = metadata.getPrimaryKeys();
        List<String> columns = metadata.getInsertInputColumns();
        if (keys.isEmpty() || !columns.containsAll(keys)) {
            throw new IllegalArgumentException("Upsert requires a primary key whose columns are supplied by the caller; "
                    + "identity, generated, and sequence-owned keys are unsupported.");
        }
        List<String> inputs = columns.stream().filter(column -> !column.equals(deletedColumn) && !column.equals(deletedAtColumn)).toList();
        List<String> mutable = inputs.stream().filter(column -> !keys.contains(column)).toList();
        String assignments = mutable.stream().map(column -> quote(column) + " = CASE WHEN incoming.changes ? "
                + literal(column) + " THEN (incoming.row_data)." + quote(column)
                + " ELSE target." + quote(column) + " END").collect(Collectors.joining(", "));
        String values = columns.stream().map(column -> column.equals(deletedColumn) ? "false"
                : column.equals(deletedAtColumn) ? "NULL::" + metadata.getColumnTypes().get(column)
                : insertValue(metadata, column)).collect(Collectors.joining(", "));
        // Count a matched active row even when only the key and lifecycle columns exist.
        if (deletedColumn != null && assignments.isEmpty()) {
            assignments = quote(keys.get(0)) + " = target." + quote(keys.get(0));
        }
        return Template.SQL.formatted(quote((tableName + "_upsert").toLowerCase(Locale.ROOT)),
                keys.stream().map(key -> "supplied.value->>" + literal(key) + " IS NULL").collect(Collectors.joining(" OR ")),
                inputs.stream().map(UpsertProvider::literal).collect(Collectors.joining(", ")),
                quote(tableName), quote(tableName),
                keys.stream().map(key -> "target." + quote(key) + " = (incoming.row_data)." + quote(key)).collect(Collectors.joining(" AND ")),
                deletedColumn == null ? "" : "AND target." + quote(deletedColumn) + " = false",
                assignments.isEmpty() ? "DO NOTHING" : "UPDATE SET " + assignments,
                columns.stream().map(UpsertProvider::quote).collect(Collectors.joining(", ")), values,
                deletedColumn == null ? "" : Template.REJECT_SKIPPED_TARGETS,
                parents.isEmpty() ? "" : Template.CHECK_PARENTS.formatted(quote(tableName), quote(tableName),
                        keys.stream().map(key -> "target." + quote(key) + " = (incoming.row_data)." + quote(key)).collect(Collectors.joining(" AND ")),
                        com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy.checks(tableName, parents)));
    }

    private static String insertValue(MetadataUtils.TableMetadata metadata, String column) {
        String supplied = "(incoming.row_data)." + quote(column);
        String defaultValue = metadata.getColumnDefaults().get(column);
        if (defaultValue == null || defaultValue.isBlank()) return supplied;
        return "CASE WHEN incoming.changes ? " + literal(column) + " THEN " + supplied
                + " ELSE (" + defaultValue + ")::" + metadata.getColumnTypes().get(column) + " END";
    }

    private static String quote(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("PostgreSQL identifier is required");
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private static String literal(String value) { return "'" + value.replace("'", "''") + "'"; }
}
