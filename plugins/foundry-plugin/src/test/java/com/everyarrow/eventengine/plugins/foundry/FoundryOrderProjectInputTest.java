package com.everyarrow.eventengine.plugins.foundry;

import com.everyarrow.eventengine.plugins.foundry.model.FoundryOrderProjectInput;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class FoundryOrderProjectInputTest {
    @Test
    void mapsOrderSelectionsDirectlyToFoundryFunctions() {
        JsonObject fulfillment = fulfillmentPackage();
        JsonObject selection = new JsonObject();
        selection.addProperty("resource", "public.sales_order");
        JsonArray operations = new JsonArray();
        List.of(
                "insert", "update", "update_list", "upsert", "delete", "hard_delete",
                "select_one", "select_all", "select_by_fk", "select_many",
                "count", "count_by_fk", "exists").forEach(operations::add);
        selection.add("operations", operations);
        fulfillment.getAsJsonArray("service_selections").add(selection);

        FoundryOrderProjectInput input = FoundryOrderProjectInput.from(fulfillment);

        assertEquals("sales_order", input.selectedTables().get(0).getAsString());
        assertEquals(13, input.tableFunctions().getAsJsonArray("sales_order").size());
        assertEquals("postgresql", input.dialect());
        assertEquals(true, input.deploymentSelection().get("included").getAsBoolean());
    }

    @Test
    void rejectsFunctionOutsideCanonicalFoundrySet() {
        JsonObject fulfillment = fulfillmentPackage();
        JsonObject selection = new JsonObject();
        selection.addProperty("resource", "customer");
        JsonArray operations = new JsonArray();
        operations.add("invent_new_function");
        selection.add("operations", operations);
        fulfillment.getAsJsonArray("service_selections").add(selection);

        assertThrows(IllegalArgumentException.class, () -> FoundryOrderProjectInput.from(fulfillment));
    }

    @Test
    void requiresTypedDdlBeforeAutomaticGeneration() {
        JsonObject fulfillment = fulfillmentPackage();
        fulfillment.getAsJsonObject("original_model_input").addProperty("format", "manual");

        assertThrows(IllegalArgumentException.class, () -> FoundryOrderProjectInput.from(fulfillment));
    }

    private JsonObject fulfillmentPackage() {
        JsonObject fulfillment = new JsonObject();
        fulfillment.addProperty("submission_id", "27a62f27-6e06-4f11-a4e4-8e9c50ecb537");
        fulfillment.addProperty("customer_id", "c45c8aba-3952-47b3-8f86-35abfd6f4828");
        fulfillment.addProperty("submission_package_sha256", "b".repeat(64));
        JsonObject input = new JsonObject();
        input.addProperty("format", "ddl");
        input.addProperty("content", "CREATE TABLE sales_order (id uuid PRIMARY KEY);");
        fulfillment.add("original_model_input", input);
        fulfillment.add("service_selections", new JsonArray());
        fulfillment.add("pipeline_candidates", new JsonArray());
        JsonObject selections = new JsonObject();
        selections.addProperty("deployment", true);
        fulfillment.add("selections", selections);
        return fulfillment;
    }
}
