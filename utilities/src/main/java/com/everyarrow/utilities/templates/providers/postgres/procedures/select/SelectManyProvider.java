package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

import com.everyarrow.utilities.db.MetadataUtils;
import com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Generates complete-key list reads, including missing and deleted key reporting. */
public final class SelectManyProvider {
    private SelectManyProvider() { }

    public static String generate(MetadataUtils.TableMetadata metadata, String table, SoftDeletePolicy policy) {
        if (policy != null) policy.validate(metadata);
        List<String> keys = metadata.getPrimaryKeys();
        if (keys.isEmpty()) return "";
        return TemplateSelectManyKeys.SQL.formatted(quote((table + "_select_many").toLowerCase(Locale.ROOT)),
                keys.size() == 1 ? "jsonb_build_object(" + literal(keys.get(0)) + ", supplied.value)" : "supplied.value",
                keys.stream().map(key -> "supplied.value->>" + literal(key) + " IS NULL").collect(Collectors.joining(" OR ")),
                keys.stream().map(SelectManyProvider::literal).collect(Collectors.joining(", ")), quote(table),
                "jsonb_build_object(" + keys.stream().map(key -> literal(key) + ", (typed.row_data)." + quote(key))
                        .collect(Collectors.joining(", ")) + ")",
                quote(table), quote(table),
                keys.stream().map(key -> "target." + quote(key) + " = (requested.row_data)." + quote(key))
                        .collect(Collectors.joining(" AND ")),
                policy == null ? "TRUE" : "target." + quote(policy.deletedColumn()) + " = false");
    }

    private static String quote(String name) { return "\"" + name.replace("\"", "\"\"") + "\""; }
    private static String literal(String name) { return "'" + name.replace("'", "''") + "'"; }
}
