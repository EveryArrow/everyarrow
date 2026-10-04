package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunnerAttemptClaimProcessorTest {
    @Test
    void admissionUsesCanonicalForwardingWithAuthenticatedCaller() throws Exception {
        String customerId = "10000000-0000-0000-0000-000000000001";
        ServiceCall call = new ServiceCall() {
            @Override
            public com.google.gson.JsonElement execute(String folder, String method, JsonObject params) {
                assertEquals("dittoe_swarm", folder);
                assertEquals("dittoe_swarm.pipeline.update_pipeline_status", method);
                assertEquals("test-only-credential", getMetadata("http.x-api-key"));
                assertTrue(getSecurityContext().isAuthenticated());
                assertEquals(customerId, params.get("customer_id").getAsString());
                assertTrue(params.get("claim_only").getAsBoolean());
                JsonObject result = new JsonObject();
                result.addProperty("accepted", true);
                return result;
            }
        };
        SecurityContext scope = new SecurityContext();
        scope.setAuthenticated(true);
        scope.setCustomerId(customerId);
        call.setSecurityContext(scope);
        call.putMetadata("http.x-api-key", "test-only-credential");
        JsonObject params = new JsonObject();
        for (String key : List.of("customer_id", "project_id", "group_id", "pipeline_id",
                "group_execution_id", "pipeline_execution_id")) {
            params.addProperty(key, customerId);
        }
        params.addProperty("instance_id", "test-pool");
        params.addProperty("instance_provider", "DOCKER");
        call.setParams(params);
        assertTrue(new RunnerAttemptClaimProcessor(new Engine()).execute(call).get("accepted").getAsBoolean());
    }

    @Test
    void unauthenticatedRequestCannotReachAdmission() {
        RunnerAttemptClaimProcessor processor = new RunnerAttemptClaimProcessor(new Engine());
        assertThrows(SecurityAccessDeniedException.class, () -> processor.execute(new ServiceCall()));
    }

    @Test
    void callerCannotClaimAnotherCustomersAttempt() {
        RunnerAttemptClaimProcessor processor = new RunnerAttemptClaimProcessor(new Engine());
        ServiceCall call = new ServiceCall();
        SecurityContext scope = new SecurityContext();
        scope.setAuthenticated(true);
        scope.setCustomerId("20000000-0000-0000-0000-000000000001");
        call.setSecurityContext(scope);
        JsonObject params = new JsonObject();
        for (String key : List.of("customer_id", "project_id", "group_id", "pipeline_id",
                "group_execution_id", "pipeline_execution_id")) {
            params.addProperty(key, "10000000-0000-0000-0000-000000000001");
        }
        params.addProperty("instance_id", "test-pool");
        params.addProperty("instance_provider", "DOCKER");
        call.setParams(params);
        assertThrows(SecurityAccessDeniedException.class, () -> processor.execute(call));
    }
}
