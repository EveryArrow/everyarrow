package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.MetadataUtils;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FoundryRequestSchemaGeneratorTest {

    @Test
    void longForeignKeyFunctionUsesTheIdentifierStoredByPostgres() {
        String table = "productmodelproductdescriptionculture";
        var schemas = FoundryRequestSchemaGenerator.generate("production", table, metadata(),
                List.of("select_by_fk"), List.of("customer_id"));
        String expected = "production." + (table + "_select_by_customer_id");
        assertTrue(schemas.containsKey(expected));
        String longName = table + "_select_by_productdescriptionid";
        assertEquals(longName.substring(0, 63), FoundryRequestSchemaGenerator.storedFunctionName(longName));
        assertEquals("a".repeat(62), FoundryRequestSchemaGenerator.storedFunctionName("a".repeat(62) + "é"));
        assertEquals("é".repeat(31), FoundryRequestSchemaGenerator.storedFunctionName("é".repeat(32)));
    }

    @Test
    void contractKeysAndMetadataUseClippedNamesAndRejectCollisions() {
        String table = "a".repeat(60);
        var schemas = FoundryRequestSchemaGenerator.generate("sales", table, metadata(), List.of("select_one"), List.of());
        String expected = "sales." + table + "_se";
        assertEquals(java.util.Set.of(expected), schemas.keySet());
        assertEquals(expected, schemas.get(expected).get("x-postgresql-function").getAsString());
        assertThrows(IllegalArgumentException.class, () -> FoundryRequestSchemaGenerator.generate(
                "sales", table, metadata(), List.of("select_one", "select_all"), List.of()));
    }

    @Test
    void generatedIdentityMatchesPostgresFunctionNameFoldingWithoutChangingSchemaCase() {
        Map<String, JsonObject> schemas = FoundryRequestSchemaGenerator.generate(
                "Sales", "OrderLine", metadata(), List.of("select_one", "count"), List.of());
        assertEquals(java.util.Set.of("Sales.orderline_select_one", "Sales.orderline_count"), schemas.keySet());
        assertEquals("Sales.orderline_select_one",
                schemas.get("Sales.orderline_select_one").get("x-postgresql-function").getAsString());
    }

    @Test
    void generatesTypedSchemasForEveryCanonicalFunctionKind() {
        MetadataUtils.TableMetadata metadata = metadata();

        Map<String, JsonObject> schemas = FoundryRequestSchemaGenerator.generate(
                "sales",
                "orders",
                metadata,
                List.of(
                        "insert", "update", "update_list", "upsert", "delete", "hard_delete",
                        "select_one", "select_all", "select_by_fk", "select_many", "count",
                        "count_by_fk", "exists"),
                List.of("customer_id"));

        assertEquals(13, schemas.size());
        assertNotNull(schemas.get("sales.orders_insert"));
        assertNotNull(schemas.get("sales.orders_update"));
        assertNotNull(schemas.get("sales.orders_update_list"));
        assertNotNull(schemas.get("sales.orders_upsert"));
        assertNotNull(schemas.get("sales.orders_delete"));
        assertNotNull(schemas.get("sales.orders_hard_delete"));
        assertNotNull(schemas.get("sales.orders_select_one"));
        assertNotNull(schemas.get("sales.orders_select_all_with_filters"));
        assertNotNull(schemas.get("sales.orders_select_by_customer_id"));
        assertNotNull(schemas.get("sales.orders_select_many"));
        assertNotNull(schemas.get("sales.orders_count"));
        assertNotNull(schemas.get("sales.orders_count_by_customer_id"));
        assertNotNull(schemas.get("sales.orders_exists"));
        assertEquals("select_many", schemas.get("sales.orders_select_many")
                .get("x-foundry-operation").getAsString());
        JsonObject keyList = schemas.get("sales.orders_select_many")
                .getAsJsonObject("properties").getAsJsonObject("ids");
        assertEquals(1, keyList.get("minItems").getAsInt());
        assertEquals(10_000, keyList.get("maxItems").getAsInt());
        assertTrue(keyList.get("uniqueItems").getAsBoolean());
    }

    @Test
    void preservesPostgresTypesAndDatabaseOwnedInsertColumns() {
        Map<String, JsonObject> schemas = FoundryRequestSchemaGenerator.generate(
                "sales", "orders", metadata(), List.of("insert", "update", "update_list"), List.of());

        JsonObject insertRow = schemas.get("sales.orders_insert")
                .getAsJsonArray("oneOf").get(0).getAsJsonObject();
        JsonObject insertProperties = insertRow.getAsJsonObject("properties");
        assertFalse(insertProperties.has("id"));
        assertFalse(insertProperties.has("created_at"));
        assertEquals("uuid", insertProperties.getAsJsonObject("customer_id").get("format").getAsString());
        assertEquals("number", insertProperties.getAsJsonObject("amount").get("type").getAsString());
        assertEquals("boolean", insertProperties.getAsJsonObject("active").get("type").getAsString());

        JsonObject update = schemas.get("sales.orders_update")
                .getAsJsonArray("oneOf").get(0).getAsJsonObject();
        assertEquals("id", update.getAsJsonArray("required").get(0).getAsString());

        JsonObject updateList = schemas.get("sales.orders_update_list");
        JsonObject ids = updateList.getAsJsonObject("properties").getAsJsonObject("ids");
        assertEquals("uuid", ids.getAsJsonObject("items").get("format").getAsString());
        JsonObject changes = updateList.getAsJsonObject("properties").getAsJsonObject("changes");
        assertFalse(changes.getAsJsonObject("properties").has("id"));
        assertFalse(changes.getAsJsonObject("properties").has("created_at"));
        assertEquals(1, changes.get("minProperties").getAsInt());
    }

    @Test
    void requiredNullableAndBatchContractsFollowMetadata() {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("id", "name", "notes", "enabled", "legacy"), List.of("id"),
                Map.of("id", "integer", "name", "text", "notes", "text", "enabled", "boolean", "legacy", "text"),
                Map.of(
                        "id", new MetadataUtils.ColumnMetadata("id", "integer", null, false, false, false),
                        "name", new MetadataUtils.ColumnMetadata("name", "text", null, false, false, false),
                        "notes", new MetadataUtils.ColumnMetadata("notes", "text", null, false, false, true),
                        "enabled", new MetadataUtils.ColumnMetadata("enabled", "boolean", "true", false, false, false),
                        "legacy", new MetadataUtils.ColumnMetadata("legacy", "text", null, false, false)));
        Map<String, JsonObject> schemas = FoundryRequestSchemaGenerator.generate(
                "public", "items", metadata, List.of("insert", "update", "upsert"), List.of());
        JsonObject insert = schemas.get("public.items_insert").getAsJsonArray("oneOf").get(0).getAsJsonObject();
        assertEquals(List.of("id", "name"), metadata.getRequiredInsertColumns());
        assertEquals(2, insert.getAsJsonArray("required").size());
        assertEquals("name", insert.getAsJsonArray("required").get(1).getAsString());
        JsonObject notes = insert.getAsJsonObject("properties").getAsJsonObject("notes");
        assertEquals("string", notes.getAsJsonArray("type").get(0).getAsString());
        assertEquals("null", notes.getAsJsonArray("type").get(1).getAsString());
        assertEquals("text", notes.get("x-postgresql-type").getAsString());
        assertEquals("string", insert.getAsJsonObject("properties").getAsJsonObject("legacy").get("type").getAsString());
        JsonObject upsert = schemas.get("public.items_upsert").getAsJsonArray("oneOf").get(0).getAsJsonObject();
        assertEquals(1, upsert.getAsJsonArray("required").size());
        assertEquals("id", upsert.getAsJsonArray("required").get(0).getAsString());
        for (String action : List.of("insert", "upsert")) {
            assertEquals(1000, schemas.get("public.items_" + action).getAsJsonArray("oneOf")
                    .get(1).getAsJsonObject().get("maxItems").getAsInt());
        }
        assertEquals(10, schemas.get("public.items_update").getAsJsonArray("oneOf")
                .get(1).getAsJsonObject().get("maxItems").getAsInt());
    }

    @Test
    void singleRecordContractsRequireEveryCompositeKeyField() {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("id", "variant", "label", "derived"), List.of("id", "variant"),
                Map.of("id", "integer", "variant", "integer", "label", "text", "derived", "text"),
                Map.of("derived", new MetadataUtils.ColumnMetadata("derived", "text", null, true, false)));
        Map<String, JsonObject> schemas = FoundryRequestSchemaGenerator.generate(
                "public", "items", metadata, List.of("select_one", "delete", "hard_delete", "update"), List.of());

        for (String action : List.of("select_one", "delete", "hard_delete")) {
            JsonObject schema = schemas.get("public.items_" + action);
            assertEquals(2, schema.getAsJsonArray("required").size());
            assertEquals("id", schema.getAsJsonArray("required").get(0).getAsString());
            assertEquals("variant", schema.getAsJsonArray("required").get(1).getAsString());
            assertEquals(2, schema.getAsJsonObject("properties").size());
        }
        JsonObject update = schemas.get("public.items_update").getAsJsonArray("oneOf").get(0).getAsJsonObject();
        assertEquals(2, update.getAsJsonArray("required").size());
        assertTrue(update.getAsJsonObject("properties").has("label"));
        assertFalse(update.getAsJsonObject("properties").has("derived"));
    }

    @Test
    void mapsPostgresArraysAndTemporalTypes() {
        JsonObject array = FoundryRequestSchemaGenerator.typeSchema("_int8");
        assertEquals("array", array.get("type").getAsString());
        assertEquals("int64", array.getAsJsonObject("items").get("format").getAsString());
        assertEquals("date-time",
                FoundryRequestSchemaGenerator.typeSchema("timestamp with time zone")
                        .get("format").getAsString());
        assertEquals("base64",
                FoundryRequestSchemaGenerator.typeSchema("bytea")
                        .get("contentEncoding").getAsString());
    }

    private static MetadataUtils.TableMetadata metadata() {
        List<String> columns = List.of("id", "customer_id", "amount", "active", "created_at");
        Map<String, String> types = new LinkedHashMap<>();
        types.put("id", "uuid");
        types.put("customer_id", "uuid");
        types.put("amount", "numeric");
        types.put("active", "boolean");
        types.put("created_at", "timestamp with time zone");

        Map<String, MetadataUtils.ColumnMetadata> details = new LinkedHashMap<>();
        details.put("id", new MetadataUtils.ColumnMetadata("id", "uuid", "gen_random_uuid()", false, true));
        details.put("customer_id", new MetadataUtils.ColumnMetadata("customer_id", "uuid", null, false, false));
        details.put("amount", new MetadataUtils.ColumnMetadata("amount", "numeric", null, false, false));
        details.put("active", new MetadataUtils.ColumnMetadata("active", "boolean", "true", false, false));
        details.put("created_at", new MetadataUtils.ColumnMetadata(
                "created_at", "timestamp with time zone", "now()", true, false));
        return new MetadataUtils.TableMetadata(columns, List.of("id"), types, details);
    }
}
