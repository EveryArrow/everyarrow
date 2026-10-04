package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FoundryDbScannerCorrelationTest {
    @Test
    void everyGeneratedReadActionUsesGet() {
        for (String operation : java.util.List.of(
                "select_one", "select_all", "select_by_fk", "select_many", "count", "count_by_fk", "exists")) {
            JsonObject schema = new JsonObject();
            schema.addProperty("x-foundry-operation", operation);
            assertEquals("GET", FoundryDbScanner.inferHttpMethod("generated_function", schema));
        }
    }

    @Test
    void discoveryWithoutGeneratedMetadataRetainsLegacyMethodInference() {
        assertEquals("POST", FoundryDbScanner.inferHttpMethod("order_insert"));
        assertEquals("PATCH", FoundryDbScanner.inferHttpMethod("order_update"));
        assertEquals("DELETE", FoundryDbScanner.inferHttpMethod("order_delete"));
        assertEquals("POST", FoundryDbScanner.inferHttpMethod("order_count"));
        assertEquals("POST", FoundryDbScanner.inferHttpMethod("order_exists"));
    }

    @Test
    void explicitOperationOverridesMisleadingTableNamesForEveryWrite() {
        java.util.Map<String, String> operations = java.util.Map.of(
                "insert", "POST", "upsert", "POST", "update", "PATCH", "update_list", "PATCH",
                "delete", "DELETE", "hard_delete", "DELETE");
        for (var operation : operations.entrySet()) {
            JsonObject schema = new JsonObject();
            schema.addProperty("x-foundry-operation", operation.getKey());
            assertEquals(operation.getValue(), FoundryDbScanner.inferHttpMethod(
                    "get_orders_" + operation.getKey(), schema));
            assertEquals(operation.getValue(), FoundryDbScanner.inferHttpMethod(
                    "delete_orders_" + operation.getKey(), schema));
        }
    }

    @Test
    void selectWordsInATableNameDoNotChangeAWriteOperation() {
        JsonObject schema = new JsonObject();
        schema.addProperty("x-foundry-operation", "insert");

        assertEquals("POST", FoundryDbScanner.inferHttpMethod(
                "order_select_by_customer_insert", schema));
    }

    @Test
    void generatedInsertFunctionsOptIntoPerchCorrelation() {
        var annotations = FoundryDbScanner.correlationAnnotations("order_insert");

        assertEquals(
                FoundryDataModelMaterializer.CORRELATION_COLUMN,
                annotations.databaseCorrelation.column);
        assertEquals(
                FoundryDataModelMaterializer.CORRELATION_SCOPE,
                annotations.databaseCorrelation.scope);
    }

    @Test
    void generatedUpdateAndUpsertFunctionsAlsoOptIntoPerchCorrelation() {
        assertEquals(
                FoundryDataModelMaterializer.CORRELATION_COLUMN,
                FoundryDbScanner.correlationAnnotations("order_update").databaseCorrelation.column);
        assertEquals(
                FoundryDataModelMaterializer.CORRELATION_COLUMN,
                FoundryDbScanner.correlationAnnotations("order_upsert").databaseCorrelation.column);
    }

    @Test
    void nonInsertFunctionsDoNotOptIntoRowCorrelation() {
        assertNull(FoundryDbScanner.correlationAnnotations("order_select_all"));
    }
}
