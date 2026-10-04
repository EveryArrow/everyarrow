package com.everyarrow.eventengine.plugins.swarm.domain;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class RunnerAttemptClaimTest {
    private JsonObject request() {
        JsonObject request = new JsonObject();
        for (String key : List.of("customer_id", "project_id", "group_id", "pipeline_id",
                "group_execution_id", "pipeline_execution_id")) {
            request.addProperty(key, "10000000-0000-0000-0000-000000000001");
        }
        request.addProperty("instance_provider", "DOCKER");
        request.addProperty("instance_id", "test-pool");
        return request;
    }

    @Test
    void claimCannotInjectAStatusOrVersionOverride() {
        JsonObject request = request();
        request.addProperty("status", "SUCCESSFUL");
        request.addProperty("status_version", 999);
        request.addProperty("claim_only", false);
        JsonObject result = RunnerAttemptClaim.parameters(request);
        assertTrue(result.get("claim_only").getAsBoolean());
        assertFalse(result.has("status"));
        assertFalse(result.has("status_version"));
        assertEquals(9, result.size());
    }

    @Test
    void missingTenantAndMalformedAttemptAreRejected() {
        JsonObject request = request();
        request.remove("customer_id");
        assertThrows(IllegalArgumentException.class, () -> RunnerAttemptClaim.parameters(request));
        JsonObject malformed = request();
        malformed.addProperty("pipeline_execution_id", "not-an-attempt");
        assertThrows(IllegalArgumentException.class, () -> RunnerAttemptClaim.parameters(malformed));
    }

    @Test
    void unsupportedProviderIsRejected() {
        JsonObject request = request();
        request.addProperty("instance_provider", "AZURE");
        assertThrows(IllegalArgumentException.class, () -> RunnerAttemptClaim.parameters(request));
    }
}
