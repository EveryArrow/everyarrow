package com.everyarrow.utilities.templates.providers.postgres.procedures;

import com.everyarrow.utilities.db.MetadataUtils;
import java.util.Locale;
import java.util.Set;

/** Explicit lifecycle columns shared by policy-aware SQL generators. */
public record SoftDeletePolicy(String deletedColumn, String deletedAtColumn) {
    public SoftDeletePolicy {
        if (deletedColumn == null || deletedColumn.isBlank() || deletedAtColumn == null || deletedAtColumn.isBlank()
                || deletedColumn.equals(deletedAtColumn)) {
            throw new IllegalArgumentException("Two distinct deletion columns are required.");
        }
    }

    public void validate(MetadataUtils.TableMetadata metadata) {
        var flag = writableColumn(metadata, deletedColumn);
        var date = writableColumn(metadata, deletedAtColumn);
        if (!Set.of("bool", "boolean").contains(flag.getTypeName().toLowerCase(Locale.ROOT))
                || !Boolean.FALSE.equals(flag.getNullable())) {
            throw new IllegalArgumentException("Deletion flag must be an existing NOT NULL boolean column.");
        }
        if (!Set.of("date", "timestamp", "timestamptz", "timestamp without time zone", "timestamp with time zone")
                .contains(date.getTypeName().toLowerCase(Locale.ROOT)) || !Boolean.TRUE.equals(date.getNullable())) {
            throw new IllegalArgumentException("Deletion date must be an existing nullable date or timestamp column.");
        }
    }

    private static MetadataUtils.ColumnMetadata writableColumn(MetadataUtils.TableMetadata metadata, String name) {
        var column = metadata.getColumnsByName().get(name);
        if (column == null || column.getTypeName() == null || column.isGeneratedColumn() || column.isIdentityColumn()
                || metadata.getPrimaryKeys().contains(name)) {
            throw new IllegalArgumentException("Deletion column '" + name + "' must exist, be writable, and not belong to the primary key.");
        }
        return column;
    }
}
