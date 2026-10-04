/*
 * Copyright (c) 2026 EveryArrow, Inc.
 * Licensed under the Apache License, Version 2.0.
 */
package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

import com.everyarrow.utilities.db.MetadataUtils;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FilteredReadTemplateTest {
    @Test
    void readAndCountShareStaticPredicatesInMetadataOrder() {
        Map<String, String> types = new LinkedHashMap<>();
        types.put("enabled", "bool");
        types.put("id", "int4");
        List<String> columns = List.of("id", "enabled");
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(columns, List.of("id"), types);
        String predicate = "((params->>'id') IS NULL OR source_row.\"id\" = (params->>'id')::integer) AND "
                + "((params->>'enabled') IS NULL OR source_row.\"enabled\" = (params->>'enabled')::boolean)";
        for (String sql : List.of(SelectProvider.generateSelectAll(metadata, "public", "items"),
                SelectProvider.generateCount(metadata, "public", "items"),
                SelectProvider.generateExists(metadata, "public", "items"))) {
            assertTrue(sql.contains("WHERE " + predicate));
            assertFalse(sql.contains("EXECUTE"));
            assertFalse(sql.contains("information_schema"));
            assertFalse(sql.contains("@x:scalar"));
            assertFalse(sql.contains("WHEN OTHERS"));
        }
        Map<String, String> reversed = new LinkedHashMap<>();
        reversed.put("id", "int4");
        reversed.put("enabled", "bool");
        assertEquals(SelectProvider.generateSelectAll(metadata, "public", "items"),
                SelectProvider.generateSelectAll(new MetadataUtils.TableMetadata(columns, List.of("id"), reversed),
                        "public", "items"));
    }

    @Test
    void quotesNamesAndPreservesExistingTextComparisonForNonNativeFamilies() {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("owner'id", "payload"), List.of(), Map.of("owner'id", "uuid", "payload", "json"));
        String sql = SelectProvider.generateSelectAll(metadata, "my\"schema", "OrderLine");
        assertTrue(sql.contains("FROM \"my\"\"schema\".\"OrderLine\""));
        assertTrue(sql.contains("(params->>'owner''id')::uuid"));
        assertTrue(sql.contains("source_row.\"payload\"::text = (params->>'payload')"));
        assertTrue(sql.contains("'[]'::json"));
    }

    @Test
    void missingFilterTypeFailsGeneration() {
        assertThrows(IllegalArgumentException.class, () -> SelectProvider.generateCount(
                new MetadataUtils.TableMetadata(List.of("id"), List.of(), Map.of()), "public", "items"));
    }
}
