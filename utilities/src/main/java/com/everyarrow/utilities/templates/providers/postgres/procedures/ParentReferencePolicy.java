package com.everyarrow.utilities.templates.providers.postgres.procedures;

import com.everyarrow.utilities.db.MetadataUtils;
import java.util.List;
import java.util.stream.Collectors;

/** Generation-time policy for a declared foreign key's referenced parent. */
public record ParentReferencePolicy(MetadataUtils.ForeignKeyReference reference, SoftDeletePolicy policy) {
    public static String checks(String childTable, List<ParentReferencePolicy> parents) {
        return parents.stream().map(parent -> parent.check(childTable)).collect(Collectors.joining("\n"));
    }

    private String check(String childTable) {
        String predicate = reference.columns().stream()
                .map(pair -> "parent." + quote(pair.parentColumn()) + " = child." + quote(pair.childColumn()))
                .collect(Collectors.joining(" AND "));
        String order = reference.columns().stream().map(pair -> "parent." + quote(pair.parentColumn()))
                .collect(Collectors.joining(", "));
        return TemplateParentReference.CHECK.formatted(quote(policy.deletedColumn()),
                quote(reference.parentSchema()) + "." + quote(reference.parentTable()), quote(childTable),
                predicate, order);
    }

    private static String quote(String value) { return "\"" + value.replace("\"", "\"\"") + "\""; }
}
