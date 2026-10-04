package com.everyarrow.utilities.templates.providers.postgres.procedures.update;

import com.everyarrow.utilities.db.MetadataUtils;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class FoundryPatchTemplateTest {
    @Test
    void policyProtectsLifecycleFieldsAndRejectsIncompleteMetadata() {
        var metadata = new MetadataUtils.TableMetadata(List.of("id", "label", "gone", "gone_at"), List.of("id"),
                Map.of("id", "integer", "label", "text", "gone", "bool", "gone_at", "timestamp"),
                Map.of("gone", new MetadataUtils.ColumnMetadata("gone", "bool", null, false, false, false),
                        "gone_at", new MetadataUtils.ColumnMetadata("gone_at", "timestamp", null, false, false, true)));
        String sql = UpdateProvider.generatePatch(metadata, "items", "gone", "gone_at");
        assertTrue(sql.contains("FOR UPDATE OF target"));
        assertTrue(sql.contains("Cannot update a soft-deleted record"));
        assertFalse(sql.contains("\"gone\" = CASE"));
        assertFalse(sql.contains("\"gone_at\" = CASE"));
        assertThrows(IllegalArgumentException.class, () -> UpdateProvider.generatePatch(metadata, "items", "gone", null));
        assertThrows(IllegalArgumentException.class, () -> UpdateProvider.generatePatch(metadata, "items", "missing", "gone_at"));
        assertThrows(IllegalArgumentException.class, () -> UpdateProvider.generatePatch(metadata, "items", "gone_at", "gone"));
    }

    @Test
    void usesCompleteKeysAndEscapesIdentifiersAndJsonKeys() {
        var metadata = new MetadataUtils.TableMetadata(List.of("id", "part", "say'\"what"),
                List.of("id", "part"), Map.of("id", "integer", "part", "integer", "say'\"what", "text"));
        String sql = UpdateProvider.generatePatch(metadata, "odd\"table");
        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION \"odd\"\"table_update\""));
        assertTrue(sql.contains("target.\"id\" = (patch.row_data).\"id\" AND target.\"part\" = (patch.row_data).\"part\""));
        assertTrue(sql.contains("patch.changes ? 'say''\"what'"));
        assertTrue(sql.contains("ELSE target.\"say'\"\"what\" END"));
        assertFalse(sql.contains("WHEN OTHERS"));
    }

    @Test
    void generationFollowsMetadataColumnOrderNotTypeMapOrder() {
        var first = new LinkedHashMap<String, String>();
        first.put("id", "integer"); first.put("label", "text");
        var second = new LinkedHashMap<String, String>();
        second.put("label", "text"); second.put("id", "integer");
        assertEquals(UpdateProvider.generatePatch(new MetadataUtils.TableMetadata(
                        List.of("id", "label"), List.of("id"), first), "items"),
                UpdateProvider.generatePatch(new MetadataUtils.TableMetadata(
                        List.of("id", "label"), List.of("id"), second), "items"));
    }
}
