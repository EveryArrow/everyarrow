package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opt-in smoke test for the permanent local EveryArrow database.
 *
 * <p>Enable with {@code EA_TEST_CONNECTION_MANIFEST=true} and provide the
 * customer/default-project ids. Database credentials continue to come from
 * the normal DB_* environment contract and are never placed in the manifest
 * or test output.</p>
 */
@EnabledIfEnvironmentVariable(
        named = "EA_TEST_CONNECTION_MANIFEST",
        matches = "(?i:true)")
final class LocalConnectionManifestIntegrationTest {

    @AfterAll
    static void closePools() {
        ConnectionPool.closeAll();
    }

    @Test
    void validatesAndReimportsProvisionedConnectionsWithoutDuplicates() throws Exception {
        ServiceCall call = serviceCall(provisionedManifest());
        ConnectionManifestService service = new ConnectionManifestService();

        JsonObject validation = service.validate(call);
        assertTrue(validation.get("valid").getAsBoolean());
        assertFalse(validation.get("applied").getAsBoolean());

        JsonObject imported = service.importManifest(call);
        assertTrue(imported.get("valid").getAsBoolean());
        assertTrue(imported.get("applied").getAsBoolean());
        JsonArray connections = imported.getAsJsonArray("connections");
        assertEquals(2, connections.size());
        connections.forEach(item -> {
            JsonObject connection = item.getAsJsonObject();
            assertEquals("unchanged", connection.get("action").getAsString());
            assertFalse(connection.has("projectAssociation"));
            assertFalse(connection.has("connectionDetails"));
            assertFalse(connection.has("connection_properties"));
        });
    }

    @Test
    void rejectsLiteralProtectedValuesBeforeApplyingAnything() throws Exception {
        JsonObject manifest = provisionedManifest();
        manifest.getAsJsonArray("connections")
                .get(0)
                .getAsJsonObject()
                .getAsJsonObject("connectionDetails")
                .addProperty("password", "must-not-enter-observability");

        JsonObject validation = new ConnectionManifestService().validate(serviceCall(manifest));

        assertEquals("success", validation.get("status").getAsString());
        assertFalse(validation.get("valid").getAsBoolean());
        assertFalse(validation.get("applied").getAsBoolean());
        assertTrue(validation.getAsJsonArray("errors").get(0).getAsString().contains("protected"));
    }

    private static JsonObject provisionedManifest() {
        JsonObject manifest = new JsonObject();
        manifest.addProperty("schemaVersion", 1);
        JsonArray connections = new JsonArray();
        connections.add(connection("Demo PostgreSQL Source"));
        connections.add(connection("Demo PostgreSQL Clean Target"));
        manifest.add("connections", connections);
        return manifest;
    }

    private static JsonObject connection(String name) {
        JsonObject connection = new JsonObject();
        connection.addProperty("name", name);
        connection.addProperty("serverType", "PostgreSQL");
        connection.add("connectionDetails", new JsonObject());
        return connection;
    }

    private static ServiceCall serviceCall(JsonObject manifest) {
        JsonObject params = new JsonObject();
        params.addProperty("customer_id", requiredEnvironment("EA_TEST_CUSTOMER_ID"));
        params.addProperty("project_id", requiredEnvironment("EA_TEST_PROJECT_ID"));
        params.add("manifest", manifest);
        ServiceCall call = new ServiceCall();
        call.setParams(params);
        return call;
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required for the local integration test");
        }
        return value.trim();
    }
}
