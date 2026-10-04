package com.everyarrow.utilities.templates.providers.postgres.procedures.update;

import com.everyarrow.utilities.db.MetadataUtils;
import com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class UpdateListProvider {
    private UpdateListProvider() { }

    public static String generate(MetadataUtils.TableMetadata metadata, String tableName, SoftDeletePolicy policy) {
        return generate(metadata, tableName, policy, List.of());
    }

    public static String generate(MetadataUtils.TableMetadata metadata, String tableName, SoftDeletePolicy policy,
            List<com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy> parents) {
        if (policy != null) policy.validate(metadata);
        List<String> keys = metadata.getPrimaryKeys();
        if (keys.isEmpty()) return "";
        List<String> mutable = metadata.getAllColumns().stream().filter(column -> !keys.contains(column)
                && !metadata.getGeneratedColumns().contains(column) && !metadata.getIdentityColumns().contains(column)
                && (policy == null || (!column.equals(policy.deletedColumn()) && !column.equals(policy.deletedAtColumn())))).toList();
        if (mutable.isEmpty()) return "";
        String assignments = mutable.stream().map(column -> quote(column) + " = CASE WHEN patch.changes ? " + literal(column)
                + " THEN (patch.row_data)." + quote(column) + " ELSE target." + quote(column) + " END").collect(Collectors.joining(", "));
        return TemplateUpdateList.SQL.formatted(quote((tableName + "_update_list").toLowerCase(Locale.ROOT)),
                keys.size() == 1 ? "jsonb_build_object(" + literal(keys.get(0)) + ", supplied.value)" : "supplied.value",
                keys.stream().map(key -> "supplied.value->>" + literal(key) + " IS NULL").collect(Collectors.joining(" OR ")),
                keys.stream().map(UpdateListProvider::literal).collect(Collectors.joining(", ")), quote(tableName),
                keyObject(keys, "(typed.row_data)."),
                mutable.stream().map(UpdateListProvider::literal).collect(Collectors.joining(", ")),
                quote(tableName), quote(tableName), quote(tableName), assignments,
                keys.stream().map(key -> "target." + quote(key) + " = (requested.row_data)." + quote(key)).collect(Collectors.joining(" AND ")),
                policy == null ? "TRUE" : "target." + quote(policy.deletedColumn()) + " = false",
                keyObject(keys, "target."),
                com.everyarrow.utilities.templates.providers.postgres.procedures.ParentReferencePolicy.checks(tableName, parents));
    }

    private static String keyObject(List<String> keys, String prefix) {
        return "jsonb_build_object(" + keys.stream().map(key -> literal(key) + ", " + prefix + quote(key))
                .collect(Collectors.joining(", ")) + ")";
    }
    private static String quote(String name) { return "\"" + name.replace("\"", "\"\"") + "\""; }
    private static String literal(String name) { return "'" + name.replace("'", "''") + "'"; }
}
