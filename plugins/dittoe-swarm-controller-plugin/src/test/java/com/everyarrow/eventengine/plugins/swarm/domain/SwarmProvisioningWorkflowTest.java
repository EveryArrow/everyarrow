package com.everyarrow.eventengine.plugins.swarm.domain;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SwarmProvisioningWorkflowTest {

    @Test
    void normalizesDatabaseServerTypesForSchemaDeserialization() {
        JsonObject pmd = pmdWithTypes("file", "DATABASE");

        SwarmProvisioningWorkflow.normalizeServerTypes(pmd);

        assertEquals("File", serverType(pmd, "sourceResourceToProcess"));
        assertEquals("Database", serverType(pmd, "targetResourceToProcess"));
    }

    @Test
    void normalizesApiAndStreamServerTypes() {
        JsonObject pmd = pmdWithTypes("Api", "stream");

        SwarmProvisioningWorkflow.normalizeServerTypes(pmd);

        assertEquals("API", serverType(pmd, "sourceResourceToProcess"));
        assertEquals("Stream", serverType(pmd, "targetResourceToProcess"));
    }

    @Test
    void leavesUnknownServerTypesVisibleForValidation() {
        JsonObject pmd = pmdWithTypes("future-type", "File");

        SwarmProvisioningWorkflow.normalizeServerTypes(pmd);

        assertEquals("future-type", serverType(pmd, "sourceResourceToProcess"));
        assertEquals("File", serverType(pmd, "targetResourceToProcess"));
    }

    @Test
    void initializesStatusesForANewExecution() {
        assertTrue(SwarmProvisioningWorkflow.shouldInitializeExecution(new JsonObject()));
    }

    @Test
    void preservesStatusesWhenContinuingAnExecution() {
        JsonObject params = new JsonObject();
        params.addProperty("continuation", true);

        assertFalse(SwarmProvisioningWorkflow.shouldInitializeExecution(params));
    }

    @Test
    void usesMetadataIdAsTheFilesystemKey() {
        assertEquals("metadata-id", SwarmProvisioningWorkflow.pipelineRuntimeKey("metadata-id"));
        assertThrows(
                IllegalArgumentException.class,
                () -> SwarmProvisioningWorkflow.pipelineRuntimeKey("pipeline/s3/object.csv"));
    }

    private static JsonObject pmdWithTypes(String sourceType, String targetType) {
        JsonObject pmd = new JsonObject();
        pmd.add("sourceResourceToProcess", resourceWithType(sourceType));
        pmd.add("targetResourceToProcess", resourceWithType(targetType));
        return pmd;
    }

    private static JsonObject resourceWithType(String type) {
        JsonObject server = new JsonObject();
        server.addProperty("type", type);
        JsonObject resource = new JsonObject();
        resource.add("server", server);
        return resource;
    }

    private static String serverType(JsonObject pmd, String resourceName) {
        return pmd.getAsJsonObject(resourceName)
                .getAsJsonObject("server")
                .get("type")
                .getAsString();
    }
}
