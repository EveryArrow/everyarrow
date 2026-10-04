/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.db;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetadataUtilsTest {

    @Test
    void retainsUnknownNullabilityAndDerivesOnlyKnownRequiredInputs() {
        assertEquals(Boolean.TRUE, MetadataUtils.parseNullable("YES"));
        assertEquals(Boolean.FALSE, MetadataUtils.parseNullable("NO"));
        assertNull(MetadataUtils.parseNullable(""));
        assertNull(MetadataUtils.parseNullable(null));
        assertNull(new MetadataUtils.ColumnMetadata("legacy", "text", null, false, false).getNullable());

        MetadataUtils.ColumnMetadata required = new MetadataUtils.ColumnMetadata("name", "text", null, false, false, false);
        assertTrue(required.isRequiredOnInsert());
        assertFalse(new MetadataUtils.ColumnMetadata("optional", "text", null, false, false, true).isRequiredOnInsert());
        assertFalse(new MetadataUtils.ColumnMetadata("defaulted", "text", "'value'", false, false, false).isRequiredOnInsert());
        assertFalse(new MetadataUtils.ColumnMetadata("generated", "text", null, true, false, false).isRequiredOnInsert());
        assertFalse(new MetadataUtils.ColumnMetadata("identity", "integer", null, false, true, false).isRequiredOnInsert());
        assertFalse(new MetadataUtils.ColumnMetadata("sequence", "integer", "nextval('ids')", false, false, false).isRequiredOnInsert());
    }

    @Test
    void identifiesDatabaseOwnedInsertColumns() {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("id", "name", "created_at", "search_vector", "identity_code"),
                List.of("id"),
                Map.of(
                        "id", "integer",
                        "name", "text",
                        "created_at", "timestamptz",
                        "search_vector", "tsvector",
                        "identity_code", "bigint"),
                Map.of(
                        "id", new MetadataUtils.ColumnMetadata(
                                "id",
                                "integer",
                                "nextval('campaign_id_seq'::regclass)",
                                false,
                                false),
                        "name", new MetadataUtils.ColumnMetadata(
                                "name",
                                "text",
                                null,
                                false,
                                false),
                        "created_at", new MetadataUtils.ColumnMetadata(
                                "created_at",
                                "timestamptz",
                                "now()",
                                false,
                                false),
                        "search_vector", new MetadataUtils.ColumnMetadata(
                                "search_vector",
                                "tsvector",
                                null,
                                true,
                                false),
                        "identity_code", new MetadataUtils.ColumnMetadata(
                                "identity_code",
                                "bigint",
                                null,
                                false,
                                true)));

        assertEquals(
                Set.of("id", "search_vector", "identity_code"),
                metadata.getDatabaseOwnedInsertColumns());
        assertEquals(List.of("name", "created_at"), metadata.getInsertInputColumns());
    }

    @Test
    void resolvesPostgresDomainToItsBaseDataType() {
        assertEquals("boolean", MetadataUtils.resolveColumnType("Flag", "boolean", "Flag"));
    }

    @Test
    void preservesJdbcTypeForOrdinaryAndUserDefinedColumns() {
        assertEquals("varchar", MetadataUtils.resolveColumnType("varchar", "character varying", null));
        assertEquals("status_enum", MetadataUtils.resolveColumnType("status_enum", "USER-DEFINED", null));
        assertEquals("Flag", MetadataUtils.resolveColumnType("Flag", null, "Flag"));
    }
}
