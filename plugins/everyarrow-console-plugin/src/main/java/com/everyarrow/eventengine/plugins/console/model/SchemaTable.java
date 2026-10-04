package com.everyarrow.eventengine.plugins.console.model;

import org.jetbrains.annotations.NotNull;

/**
 * Class representing a schema and table pair.
 */
public record SchemaTable(String id, String schema, String table) {

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;

        SchemaTable other = (SchemaTable) obj;
        return id.equals(other.id) && schema.equals(other.schema) && table.equals(other.table);
    }

    @NotNull
    @Override
    public String toString() {
        return id + ": " + schema + "." + table;
    }
}