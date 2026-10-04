package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.MetadataUtils;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoundryFilterSqlTest {
    @Test
    void filteredActionsBindNumericAndBooleanValuesAndPreserveDatabaseFailures() {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("id", "enabled"), List.of("id"),
                Map.of("id", "integer", "enabled", "boolean"), Map.of());

        List<String> functions = List.of(
                FoundrySqlFunctionGenerator.generateSelectAll(metadata, "public", "items"),
                FoundrySqlFunctionGenerator.generateCount(metadata, "public", "items"),
                FoundrySqlFunctionGenerator.generateExists(metadata, "public", "items"));

        for (String sql : functions) {
            assertTrue(sql.contains("((params->>'filter.id') IS NULL OR source_row.\"id\" = (params->>'filter.id')::integer)"));
            assertTrue(sql.contains("((params->>'filter.enabled') IS NULL OR source_row.\"enabled\" = (params->>'filter.enabled')::boolean)"));
            assertTrue(sql.contains("FROM \"public\".\"items\" AS source_row"));
            assertFalse(sql.contains("information_schema"));
            assertFalse(sql.contains("EXECUTE"));
            assertFalse(sql.contains("WHEN OTHERS"));
            assertFalse(sql.contains("SQLERRM"));
        }
    }
}
