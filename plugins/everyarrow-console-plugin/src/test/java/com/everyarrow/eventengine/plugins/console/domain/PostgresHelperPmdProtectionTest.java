package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.utilities.security.CryptoUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostgresHelperPmdProtectionTest {
    @Test
    void encryptsAndDecryptsProtectedValuesAcrossTheCompletePmd() throws Exception {
        JsonObject pmd = pipelineMetadata();
        String encryptionKey = CryptoUtils.generateKey();

        PostgresHelper.protectPipelineMetadata(
                pmd,
                encryptionKey,
                List.of(),
                true);

        assertTrue(sourceDetails(pmd).get("host").getAsString().startsWith("AESGCM["));
        assertNotEquals("source-password", sourceDetails(pmd).get("password").getAsString());
        assertNotEquals("target-password", targetDetails(pmd).get("password").getAsString());
        assertNotEquals("behavior-secret", behaviorProperties(pmd).get("api_key").getAsString());
        assertNotEquals("global-secret", pmd.getAsJsonObject("globalProperties")
                .get("api_key").getAsString());
        assertNotEquals("source.example.test", sourceDetails(pmd).get("host").getAsString());
        assertNotEquals("service-account", credentials(pmd).get("type").getAsString());
        assertNotEquals("credential-private-key", credentials(pmd).get("private_key").getAsString());

        PostgresHelper.protectPipelineMetadata(
                pmd,
                encryptionKey,
                List.of(),
                false);

        assertEquals("source-password", sourceDetails(pmd).get("password").getAsString());
        assertEquals("target-password", targetDetails(pmd).get("password").getAsString());
        assertEquals("behavior-secret", behaviorProperties(pmd).get("api_key").getAsString());
        assertEquals("global-secret", pmd.getAsJsonObject("globalProperties")
                .get("api_key").getAsString());
        assertEquals("source.example.test", sourceDetails(pmd).get("host").getAsString());
        assertEquals("service-account", credentials(pmd).get("type").getAsString());
        assertEquals("credential-private-key", credentials(pmd).get("private_key").getAsString());
    }

    @Test
    void refusesToPersistPmdWithoutAnEncryptionKey() {
        assertThrows(
                ServiceCallHandlerException.class,
                () -> PostgresHelper.protectPipelineMetadata(
                        pipelineMetadata(),
                        null,
                        List.of(),
                        true));
    }

    @Test
    void preservesSeededPlaintextOnlyInLocalCompatibilityMode() throws Exception {
        JsonObject pmd = pipelineMetadata();
        String encryptionKey = CryptoUtils.generateKey();

        PostgresHelper.protectPipelineMetadata(
                pmd,
                encryptionKey,
                List.of(),
                false,
                true);

        assertEquals("source.example.test", sourceDetails(pmd).get("host").getAsString());
        assertEquals("source-password", sourceDetails(pmd).get("password").getAsString());

        assertThrows(
                RuntimeException.class,
                () -> PostgresHelper.protectPipelineMetadata(
                        pipelineMetadata(),
                        encryptionKey,
                        List.of(),
                        false,
                        false));
    }

    private JsonObject pipelineMetadata() {
        JsonObject behavior = new JsonObject();
        JsonObject behaviorProperties = new JsonObject();
        behaviorProperties.addProperty("api_key", "behavior-secret");
        behavior.add("properties", behaviorProperties);
        JsonArray behaviors = new JsonArray();
        behaviors.add(behavior);

        JsonObject globals = new JsonObject();
        globals.addProperty("api_key", "global-secret");
        JsonObject credentials = new JsonObject();
        credentials.addProperty("type", "service-account");
        credentials.addProperty("private_key", "credential-private-key");
        globals.add("credentials", credentials);

        JsonObject pmd = new JsonObject();
        pmd.add("behaviors", behaviors);
        pmd.add("globalProperties", globals);
        pmd.add("sourceResourceToProcess", resource("source-password"));
        pmd.add("targetResourceToProcess", resource("target-password"));
        return pmd;
    }

    private JsonObject resource(String password) {
        JsonObject details = new JsonObject();
        details.addProperty("host", "source.example.test");
        details.addProperty("password", password);
        JsonObject server = new JsonObject();
        server.add("connectionDetails", details);
        JsonObject resource = new JsonObject();
        resource.add("server", server);
        return resource;
    }

    private JsonObject sourceDetails(JsonObject pmd) {
        return pmd.getAsJsonObject("sourceResourceToProcess")
                .getAsJsonObject("server")
                .getAsJsonObject("connectionDetails");
    }

    private JsonObject targetDetails(JsonObject pmd) {
        return pmd.getAsJsonObject("targetResourceToProcess")
                .getAsJsonObject("server")
                .getAsJsonObject("connectionDetails");
    }

    private JsonObject behaviorProperties(JsonObject pmd) {
        return pmd.getAsJsonArray("behaviors")
                .get(0)
                .getAsJsonObject()
                .getAsJsonObject("properties");
    }

    private JsonObject credentials(JsonObject pmd) {
        return pmd.getAsJsonObject("globalProperties").getAsJsonObject("credentials");
    }
}
