package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseToDittoeFoundryDemoWorkflowTest {
    @Test
    void completesConnectionsModelFoundryAndDittoeInOneRun() {
        FakeOperations operations = new FakeOperations(false);
        JsonObject result = new DatabaseToDittoeFoundryDemoWorkflow(operations).run(request());

        assertTrue(result.get("success").getAsBoolean());
        assertEquals("ready", result.get("status").getAsString());
        assertEquals(List.of(
                        "query:get_supported_servers_with_properties",
                        "event:test_connection",
                        "event:test_connection",
                        "event:create_customer_server",
                        "event:create_customer_server",
                        "model:validate",
                        "model:create",
                        "event:create_foundry_project",
                        "event:generate_foundry_api",
                        "query:get_server_resources",
                        "dittoe:create"),
                operations.calls);

        JsonObject artifacts = result.getAsJsonObject("artifacts");
        assertEquals(101, artifacts.get("source_connection_id").getAsInt());
        assertEquals(102, artifacts.get("target_connection_id").getAsInt());
        assertEquals("model-1", artifacts.get("model_id").getAsString());
        assertEquals("project-1", artifacts.get("foundry_project_id").getAsString());
        assertEquals(14, artifacts.get("foundry_endpoint_count").getAsInt());
        assertEquals(
                "postman_collection",
                artifacts.get("foundry_documentation_artifact").getAsString());
        assertEquals("group-1", artifacts.get("orchestration_id").getAsString());
        assertEquals(8, result.getAsJsonArray("completed_steps").size());
        assertTrue(operations.connectionPayloads.stream().allMatch(details ->
                details.has("user") && !details.has("username")));
    }

    @Test
    void returnsPartialEvidenceWhenFoundryGenerationFails() {
        FakeOperations operations = new FakeOperations(Failure.GENERATION);
        JsonObject result = new DatabaseToDittoeFoundryDemoWorkflow(operations).run(request());

        assertFalse(result.get("success").getAsBoolean());
        assertEquals("failed", result.get("status").getAsString());
        assertTrue(result.getAsJsonObject("error").get("message").getAsString()
                .contains("generation denied"));
        assertTrue(result.getAsJsonObject("artifacts").has("model_id"));
        assertFalse(result.getAsJsonObject("artifacts").has("orchestration_id"));
        assertFalse(operations.calls.contains("dittoe:create"));
    }

    @Test
    void stopsBeforePersistenceWhenAConnectionTestFails() {
        FakeOperations operations = new FakeOperations(Failure.CONNECTION_TEST);

        JsonObject result = new DatabaseToDittoeFoundryDemoWorkflow(operations).run(request());

        assertFalse(result.get("success").getAsBoolean());
        assertTrue(result.getAsJsonObject("error").get("message").getAsString()
                .contains("Source connection test failed"));
        assertFalse(operations.calls.contains("event:create_customer_server"));
        assertTrue(result.getAsJsonObject("artifacts").isEmpty());
    }

    private static ServiceCall request() {
        JsonObject params = new JsonObject();
        params.addProperty("customer_id", "11111111-1111-1111-1111-111111111111");
        params.addProperty("name", "Sales database demo");
        params.addProperty("target_schema", "sales_api");
        params.addProperty("perch_environment", "Development");
        params.add("source_connection", connection("source", "source_db"));
        params.add("target_connection", connection("target", "target_db"));

        JsonObject model = new JsonObject();
        model.addProperty("name", "Sales model");
        model.addProperty("dialect", "postgresql");
        model.addProperty("ddl_text", "CREATE TABLE customers (id uuid PRIMARY KEY);");
        params.add("model", model);

        ServiceCall call = new ServiceCall(new Engine());
        call.setType("create_database_to_dittoe_foundry_demo");
        call.setParams(params);
        SecurityContext context = new SecurityContext();
        context.setAuthenticated(true);
        context.setPrincipalId("22222222-2222-2222-2222-222222222222");
        context.setCustomerId("11111111-1111-1111-1111-111111111111");
        call.setSecurityContext(context);
        return call;
    }

    private static JsonObject connection(String name, String database) {
        JsonObject properties = new JsonObject();
        properties.addProperty("host", "db.example.test");
        properties.addProperty("port", 5432);
        properties.addProperty("database", database);
        properties.addProperty("username", "demo");
        properties.addProperty("password", "not-a-real-secret");
        JsonObject connection = new JsonObject();
        connection.addProperty("name", name);
        connection.addProperty("type", "Database");
        connection.addProperty("supported_server_name", "PostgreSQL");
        connection.add("connection_properties", properties);
        return connection;
    }

    private static final class FakeOperations
            implements DatabaseToDittoeFoundryDemoWorkflow.Operations {
        private final List<String> calls = new ArrayList<>();
        private final Failure failure;
        private int nextConnectionId = 101;
        private final List<JsonObject> connectionPayloads = new ArrayList<>();

        private FakeOperations(boolean failGeneration) {
            this(failGeneration ? Failure.GENERATION : Failure.NONE);
        }

        private FakeOperations(Failure failure) {
            this.failure = failure;
        }

        @Override
        public JsonObject foundryEvent(ServiceCall parentCall, String type, JsonObject params) {
            calls.add("event:" + type);
            JsonObject result = new JsonObject();
            result.addProperty("success", true);
            switch (type) {
                case "test_connection" -> {
                    if (failure == Failure.CONNECTION_TEST) {
                        result.addProperty("success", false);
                        result.addProperty("message", "connection refused");
                    }
                }
                case "create_customer_server" -> {
                    connectionPayloads.add(params.getAsJsonObject("connection_properties").deepCopy());
                    result.addProperty("id", nextConnectionId++);
                }
                case "create_foundry_project" -> result.addProperty("id", "project-1");
                case "generate_foundry_api" -> {
                    if (failure == Failure.GENERATION) {
                        result.addProperty("success", false);
                        result.addProperty("message", "generation denied");
                    } else {
                        result.addProperty("endpoints_count", 14);
                    }
                }
                default -> {
                }
            }
            return result;
        }

        @Override
        public JsonObject foundryQuery(ServiceCall parentCall, String type, JsonObject params) {
            calls.add("query:" + type);
            if ("get_supported_servers_with_properties".equals(type)) {
                JsonObject postgres = new JsonObject();
                postgres.addProperty("id", 1);
                postgres.addProperty("name", "PostgreSQL");
                JsonArray servers = new JsonArray();
                servers.add(postgres);
                JsonObject result = new JsonObject();
                result.add("data", servers);
                return result;
            }
            JsonObject customer = new JsonObject();
            customer.addProperty("resourceID", 1);
            customer.addProperty("resourceName", "customers");
            customer.add("resourceProperties", new JsonObject());
            customer.add("fields", new JsonArray());
            JsonArray resources = new JsonArray();
            resources.add(customer);
            JsonObject result = new JsonObject();
            result.add("data", resources);
            return result;
        }

        @Override
        public JsonObject validateModel(ServiceCall parentCall, JsonObject params) {
            calls.add("model:validate");
            JsonObject column = new JsonObject();
            column.addProperty("name", "id");
            column.addProperty("type", "uuid");
            JsonArray columns = new JsonArray();
            columns.add(column);
            JsonObject table = new JsonObject();
            table.addProperty("name", "customers");
            table.add("columns", columns);
            JsonArray tables = new JsonArray();
            tables.add(table);
            JsonObject definition = new JsonObject();
            definition.add("tables", tables);
            JsonObject result = new JsonObject();
            result.addProperty("success", true);
            result.add("field_metadata", new JsonArray());
            result.add("model_definition", definition);
            return result;
        }

        @Override
        public JsonObject createModel(ServiceCall parentCall, JsonObject params) {
            calls.add("model:create");
            JsonObject result = new JsonObject();
            result.addProperty("id", "model-1");
            return result;
        }

        @Override
        public JsonObject createOrchestration(ServiceCall parentCall, JsonObject params) {
            calls.add("dittoe:create");
            assertEquals(1, params.getAsJsonArray("pipeline_metadata_list").size());
            assertEquals("project-1", params.get("project_id").getAsString());
            JsonObject result = new JsonObject();
            result.addProperty("pipeline_metadata_group_id", "group-1");
            JsonObject dependencies = new JsonObject();
            dependencies.add("Sales database demo - customers to customers", new JsonArray());
            result.add("dependencies", dependencies);
            JsonArray order = new JsonArray();
            order.add("Sales database demo - customers to customers");
            result.add("execution_order", order);
            return result;
        }
    }

    private enum Failure {
        NONE,
        CONNECTION_TEST,
        GENERATION
    }
}
