package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonParser;
import com.everyarrow.utilities.db.MetadataUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FoundryTableConfigurationTest {
    @ParameterizedTest
    @ValueSource(strings = {"insert", "update"})
    void rejectsConflictingWriteModes(String action) {
        var json = JsonParser.parseString("{\"items\":[\"upsert\",\"" + action + "\"]}").getAsJsonObject();
        var error = assertThrows(IllegalArgumentException.class, () -> FoundryTableConfiguration.parse(json));
        assertTrue(error.getMessage().contains("choose Upsert or Insert + Update"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"[\"upsert\",\"hard_delete\",\"select_all\"]", "[\"insert\",\"update\",\"hard_delete\",\"select_all\"]"})
    void acceptsExclusiveWritePlans(String actions) {
        var json = JsonParser.parseString("{\"items\":" + actions + "}").getAsJsonObject();
        assertDoesNotThrow(() -> FoundryTableConfiguration.parse(json));
    }
    @Test
    void retainsExplicitColumnsWhenOnlyReadsAreSelectedAndPreventsDiscardingPolicy() {
        var json = JsonParser.parseString("""
                {"sales.items":{"functions":["select_all","count"],
                  "soft_delete":{"deleted_column":"gone","deleted_at_column":"gone_at"}}}
                """).getAsJsonObject();
        var options = FoundryTableConfiguration.parse(json).get("sales.items");
        assertEquals(List.of("select_all", "count"), options.functions());
        assertEquals("gone", options.softDelete().deletedColumn());
        assertEquals("gone_at", options.softDelete().deletedAtColumn());
        assertEquals(options, FoundryTableConfiguration.parse(JsonParser.parseString(json.toString()).getAsJsonObject()).get("sales.items"));
        assertThrows(IllegalStateException.class, () -> FoundryTableConfiguration.parseFunctions(json));
    }

    @ParameterizedTest
    @ValueSource(strings = {"date", "timestamp", "timestamptz", "timestamp without time zone", "timestamp with time zone"})
    void validatesActualWritableColumnMetadata(String dateType) {
        var policy = new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at");
        assertDoesNotThrow(() -> policy.validate(metadata("bool", false, dateType, true)));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(metadata("bool", true, dateType, true)));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(metadata("bool", null, dateType, true)));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(metadata("text", false, dateType, true)));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(metadata("bool", false, dateType, false)));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(metadata("bool", false, dateType, null)));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(metadata("bool", false, "text", true)));
        assertThrows(IllegalArgumentException.class, () -> new FoundryTableConfiguration.SoftDeleteColumns("missing", "gone_at")
                .validate(metadata("bool", false, dateType, true)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"functions\":[\"hard_delete\"],\"soft_delete\":{\"deleted_column\":\"gone\",\"deleted_at_column\":\"gone_at\"}}",
            "{\"functions\":[\"delete\"],\"soft_delete\":{\"deleted_column\":\"gone\"}}",
            "{\"functions\":[],\"soft_delete\":null}",
            "{\"functions\":[],\"soft_delete\":{\"deleted_column\":\"gone\",\"deleted_at_column\":\"gone\"}}",
            "{\"functions\":[],\"soft_deleet\":{}}"
    })
    void rejectsInvalidPolicyConfiguration(String options) {
        assertThrows(IllegalArgumentException.class, () -> FoundryTableConfiguration.parse(
                JsonParser.parseString("{\"items\":" + options + "}").getAsJsonObject()));
    }

    private static MetadataUtils.TableMetadata metadata(String flagType, Boolean flagNullable, String dateType, Boolean dateNullable) {
        return new MetadataUtils.TableMetadata(List.of("gone", "gone_at"), List.of(), Map.of("gone", flagType, "gone_at", dateType),
                Map.of("gone", new MetadataUtils.ColumnMetadata("gone", flagType, null, false, false, flagNullable),
                        "gone_at", new MetadataUtils.ColumnMetadata("gone_at", dateType, null, false, false, dateNullable)));
    }

    @Test
    void preservesQualifiedNamesAndExplicitEmptySelectionsWithoutChangingSavedJson() {
        var json = JsonParser.parseString("""
                {"sales.items":[" SELECT_ALL ","count","select_all"],"audit.items":[]}
                """).getAsJsonObject();
        String original = json.toString();
        var result = FoundryTableConfiguration.parseFunctions(json);
        assertEquals(List.of("select_all", "count"), result.get("sales.items"));
        assertEquals(List.of(), result.get("audit.items"));
        assertEquals(original, json.toString());
        assertThrows(UnsupportedOperationException.class, () -> result.get("sales.items").add("insert"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"items\":null}", "{\"items\":\"delete\"}", "{\"items\":[3]}",
            "{\"items\":[\"delete\"]}", "{\"items\":{\"functions\":[\"delete\"]}}",
            "{\"items\":[null]}", "{\"\":[\"count\"]}",
            "{\"items\":[\"unknown\"]}", "{\"items\":[\"delete\",\"hard_delete\"]}"
    })
    void rejectsInvalidConfigurationBeforeGeneration(String json) {
        assertThrows(IllegalArgumentException.class, () -> FoundryTableConfiguration.parseFunctions(
                JsonParser.parseString(json).getAsJsonObject()));
    }
}
