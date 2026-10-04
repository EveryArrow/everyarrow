package com.everyarrow.utilities.templates.providers.postgres.procedures.delete;

import com.everyarrow.utilities.db.MetadataUtils;
import com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class SoftDeleteProvider {
    private SoftDeleteProvider() { }
    public record ChildReference(MetadataUtils.ForeignKeyReference reference, SoftDeletePolicy policy) { }

    public static String generate(MetadataUtils.TableMetadata metadata, String tableName, SoftDeletePolicy policy,
                                  List<ChildReference> children) {
        policy.validate(metadata);
        List<String> keys = metadata.getPrimaryKeys();
        if (keys.isEmpty()) return "";
        String checks = children.stream().map(SoftDeleteProvider::childCheck).collect(Collectors.joining("\n"));
        return TemplateSoftDelete.SQL.formatted(quote((tableName + "_delete").toLowerCase(Locale.ROOT)), quote(tableName),
                keys.stream().map(key -> "p_data->>" + literal(key) + " IS NULL").collect(Collectors.joining(" OR ")),
                keys.stream().map(SoftDeleteProvider::literal).collect(Collectors.joining(", ")), quote(tableName),
                keys.stream().map(key -> "target." + quote(key) + " = (p_data->>" + literal(key) + ")::" + metadata.getColumnTypes().get(key))
                        .collect(Collectors.joining(" AND ")), quote(policy.deletedColumn()), checks,
                quote(tableName), quote(policy.deletedColumn()), quote(policy.deletedAtColumn()),
                keys.stream().map(key -> "target." + quote(key) + " = v_parent." + quote(key)).collect(Collectors.joining(" AND ")));
    }

    private static String childCheck(ChildReference child) {
        var reference = child.reference();
        if (reference.columns().isEmpty()) throw new IllegalArgumentException("Child reference requires column pairs.");
        String table = quote(reference.childSchema()) + "." + quote(reference.childTable());
        String predicate = reference.columns().stream().map(column -> "child." + quote(column.childColumn())
                + " = v_parent." + quote(column.parentColumn())).collect(Collectors.joining(" AND "));
        return TemplateSoftDelete.CHILD_CHECK.formatted(table, predicate,
                child.policy() == null ? "TRUE" : "child." + quote(child.policy().deletedColumn()) + " = false",
                literal("Cannot soft-delete: active child records reference this row in " + reference.childSchema() + "." + reference.childTable() + "."));
    }
    private static String quote(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("PostgreSQL identifier is required");
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }
    private static String literal(String value) { return "'" + value.replace("'", "''") + "'"; }
}
