package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseToDittoeFoundryPipelinePlannerTest {
    private final DatabaseToDittoeFoundryPipelinePlanner planner =
            new DatabaseToDittoeFoundryPipelinePlanner();

    @Test
    void buildsOneMinimalPmdPerModelTable() {
        JsonArray pipelines = planner.plan(
                resources("customers", "orders"),
                server(10, "source", null),
                server(20, "target", "demo_api"),
                model("customers", "orders"),
                new JsonObject(),
                "Sales demo");

        assertEquals(2, pipelines.size());
        JsonObject customers = pipelines.get(0).getAsJsonObject();
        assertEquals("Sales demo - customers to customers", customers.get("shortName").getAsString());
        assertEquals("DatabaseToDatabase", customers.get("templateType").getAsString());
        assertEquals("demo_api", customers
                .getAsJsonObject("targetResourceToProcess")
                .getAsJsonObject("resourceProperties")
                .get("schema")
                .getAsString());
        assertEquals(4, customers.getAsJsonArray("behaviors").size());
        JsonObject idField = customers
                .getAsJsonObject("targetResourceToProcess")
                .getAsJsonArray("fields")
                .get(0)
                .getAsJsonObject();
        assertEquals("UUID", idField.get("dataType").getAsString());
        assertFalse(idField.has("type"));
    }

    @Test
    void supportsExplicitSourceToTargetTableMappings() {
        JsonObject mappings = new JsonObject();
        mappings.addProperty("legacy_customer", "customers");

        JsonArray pipelines = planner.plan(
                resources("legacy_customer"),
                server(10, "source", null),
                server(20, "target", "demo_api"),
                model("customers"),
                mappings,
                "CRM");

        assertEquals("customers", pipelines.get(0).getAsJsonObject()
                .getAsJsonObject("targetResourceToProcess")
                .get("resourceName")
                .getAsString());
    }

    @Test
    void reportsDiscoveredResourcesWhenAModelTableIsMissing() {
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> planner.plan(
                        resources("customers"),
                        server(10, "source", null),
                        server(20, "target", "demo_api"),
                        model("orders"),
                        new JsonObject(),
                        "Sales"));

        assertTrue(error.getMessage().contains("orders"));
        assertTrue(error.getMessage().contains("customers"));
    }

    private static JsonArray resources(String... names) {
        JsonArray resources = new JsonArray();
        int id = 1;
        for (String name : names) {
            JsonObject resource = new JsonObject();
            resource.addProperty("resourceID", id++);
            resource.addProperty("resourceName", name);
            resource.add("resourceProperties", new JsonObject());
            resource.add("fields", new JsonArray());
            resources.add(resource);
        }
        return resources;
    }

    private static JsonObject server(int id, String name, String schema) {
        JsonObject details = new JsonObject();
        details.addProperty("databaseType", "PostgreSQLServer");
        if (schema != null) {
            details.addProperty("schema", schema);
        }
        JsonObject server = new JsonObject();
        server.addProperty("id", id);
        server.addProperty("name", name);
        server.addProperty("type", "Database");
        server.add("connectionDetails", details);
        return server;
    }

    private static JsonObject model(String... tableNames) {
        JsonArray tables = new JsonArray();
        for (String tableName : tableNames) {
            JsonObject column = new JsonObject();
            column.addProperty("name", "id");
            column.addProperty("type", "uuid");
            JsonArray columns = new JsonArray();
            columns.add(column);
            JsonObject table = new JsonObject();
            table.addProperty("name", tableName);
            table.add("columns", columns);
            tables.add(table);
        }
        JsonObject model = new JsonObject();
        model.add("tables", tables);
        return model;
    }
}
