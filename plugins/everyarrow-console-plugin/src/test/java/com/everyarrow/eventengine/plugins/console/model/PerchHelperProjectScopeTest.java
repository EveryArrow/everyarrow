package com.everyarrow.eventengine.plugins.console.model;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PerchHelperProjectScopeTest {

    @Test
    void resolvesProjectFromRequestParameters() {
        ServiceCall call = callWithProject("project-1");

        assertEquals("project-1", PerchHelper.projectId(call));
    }

    @Test
    void resolvesAuthoritativeProjectMetadata() {
        ServiceCall call = callWithProject(null);
        call.putMetadata("project.id", "project-1");

        assertEquals("project-1", PerchHelper.projectId(call));
    }

    @Test
    void rejectsConflictingProjectScopes() {
        ServiceCall call = callWithProject("project-2");
        call.putMetadata("project.id", "project-1");

        assertThrows(IllegalArgumentException.class, () -> PerchHelper.projectId(call));
    }

    @Test
    void sendsProjectScopeOnStandaloneJobStart() throws Exception {
        CapturingPerchHelper helper = new CapturingPerchHelper();
        ServiceCall call = callWithProject("project-1");
        call.getParams().addProperty("customer_id", "customer-1");

        assertEquals("execution-1", helper.startStandaloneJob(
                call, "create_orchestration", "everyarrow-console", "console", "Create orchestration"));
        assertEquals("project-1", helper.startParams.get("project_id").getAsString());
        assertEquals("customer-1", helper.startParams.get("customer_id").getAsString());
        assertEquals("local", helper.startParams.get("runtime_env").getAsString());
    }

    private ServiceCall callWithProject(String projectId) {
        ServiceCall call = new ServiceCall(new Engine());
        JsonObject params = new JsonObject();
        if (projectId != null) {
            params.addProperty("project_id", projectId);
        }
        call.setParams(params);
        return call;
    }

    private static final class CapturingPerchHelper extends PerchHelper {
        private JsonObject startParams;

        private CapturingPerchHelper() {
            super(() -> "local");
        }

        @Override
        public JsonObject executeObject(ServiceCall call, String methodName, JsonObject params) {
            if ("get_job_by_name".equals(methodName)) {
                JsonObject result = new JsonObject();
                result.addProperty("job_id", "job-1");
                return result;
            }
            if ("start_job".equals(methodName)) {
                startParams = params.deepCopy();
                JsonObject result = new JsonObject();
                result.addProperty("job_execution_id", "execution-1");
                return result;
            }
            return new JsonObject();
        }
    }
}
