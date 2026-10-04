package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.MetadataUtils;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FoundryCompositeKeySqlTest {
    private final MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
            List.of("id", "variant", "label", "derived"), List.of("id", "variant"),
            Map.of("id", "integer", "variant", "integer", "label", "text", "derived", "text"),
            Map.of("derived", new MetadataUtils.ColumnMetadata("derived", "text", null, true, false)));

    @Test
    void readsAndDeletesPredicateOnTheWholeKey() {
        for (String sql : List.of(
                FoundrySqlFunctionGenerator.generateSelectOne(metadata, "items"),
                FoundrySqlFunctionGenerator.generateHardDelete(metadata, "items"))) {
            assertTrue(sql.contains("\"items\".\"id\" = (p_data->>'id')::integer AND "
                    + "\"items\".\"variant\" = (p_data->>'variant')::integer"));
        }
    }

    @Test
    void writesRejectMissingKeyPartsAndPatchOnlySuppliedWritableColumns() {
        String update = FoundrySqlFunctionGenerator.generateUpdate(metadata, "items");
        assertTrue(update.contains("target.\"id\" = (patch.row_data).\"id\" AND "
                + "target.\"variant\" = (patch.row_data).\"variant\""));
        assertTrue(update.contains("supplied.value->>'id' IS NULL OR supplied.value->>'variant' IS NULL"));
        assertTrue(update.contains("\"label\" = CASE WHEN patch.changes ? 'label'"));
        assertTrue(update.contains("ELSE target.\"label\" END"));
        assertFalse(update.contains("\"derived\" ="));
        for (String sql : List.of(FoundrySqlFunctionGenerator.generateHardDelete(metadata, "items"))) {
            assertTrue(sql.contains("p_data->>'id' IS NULL OR p_data->>'variant' IS NULL"));
            assertTrue(sql.contains("ERRCODE = '22023'"));
        }
    }

    @Test
    void softDeleteNeverInfersMarkersOrFallsBackToPhysicalDelete() {
        for (String marker : List.of("label", "is_active", "is_active_row", "isValid")) {
            var table = new MetadataUtils.TableMetadata(List.of("id", marker), List.of("id"),
                    Map.of("id", "integer", marker, "boolean"));
            var error = assertThrows(IllegalArgumentException.class,
                    () -> FoundrySqlFunctionGenerator.generateDelete(table, "items"));
            assertTrue(error.getMessage().contains("explicitly configured"));
        }
    }
}
