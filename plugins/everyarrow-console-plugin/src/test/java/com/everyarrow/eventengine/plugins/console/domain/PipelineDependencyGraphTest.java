package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PipelineDependencyGraphTest {
    @Test
    void ordersReferencedTablesBeforeForeignKeyTables() {
        JsonArray pipelines = pipelines("order_items", "orders", "customers");

        PipelineDependencyGraph.Plan plan = PipelineDependencyGraph.plan(
                pipelines,
                Map.of(
                        "order_items", List.of("orders"),
                        "orders", List.of("customers"),
                        "customers", List.of()));

        assertEquals(List.of("customers", "orders", "order_items"), plan.executionOrder());
        assertEquals("customers",
                plan.orderedPipelines().get(0).getAsJsonObject().get("shortName").getAsString());
    }

    @Test
    void rejectsForeignKeyCyclesInsteadOfInventingAnOrder() {
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> PipelineDependencyGraph.plan(
                        pipelines("accounts", "users"),
                        Map.of("accounts", List.of("users"), "users", List.of("accounts"))));

        assertTrue(error.getMessage().contains("cycle"));
        assertTrue(error.getMessage().contains("accounts"));
        assertTrue(error.getMessage().contains("users"));
    }

    @Test
    void preservesInputOrderForIndependentTables() {
        PipelineDependencyGraph.Plan plan =
                PipelineDependencyGraph.plan(pipelines("zeta", "alpha"), Map.of());

        assertEquals(List.of("zeta", "alpha"), plan.executionOrder());
    }

    private static JsonArray pipelines(String... names) {
        JsonArray pipelines = new JsonArray();
        for (String name : names) {
            JsonObject pipeline = new JsonObject();
            pipeline.addProperty("shortName", name);
            pipelines.add(pipeline);
        }
        return pipelines;
    }
}
