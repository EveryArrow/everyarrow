package com.everyarrow.eventengine.plugins.swarm.model;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class PerchHelperTest {

    @AfterEach
    void resetEnvironment() {
        Environment.reset();
    }

    @Test
    void startJobUsesPerchRegistryContract() throws Exception {
        Environment.put("EA_PERCH_RUNTIME_ENV", "test");
        Environment.put("EA_EVENT_MANAGER_SERVICE_PRINCIPAL_ID", "service-principal-1");
        CapturingPerchHelper helper = new CapturingPerchHelper();
        ServiceCall call = new ServiceCall();
        JsonObject callParams = new JsonObject();
        callParams.addProperty("project_id", "project-1");
        JsonObject executionContext = new JsonObject();
        executionContext.addProperty("provider", "DOCKER");
        executionContext.addProperty("artifact_sha256", "abc123");
        callParams.add("execution_context", executionContext);
        call.setParams(callParams);

        String executionId = helper.startJob(call, helper.customerId(call), "job-unit-1", "group-exec-1", "customers/customer-1/orchestrations/group-1/run-1/pipelines/pipeline-1/1234");

        JsonObject stored = JsonParser.parseString(helper.params.get("custom_json_object").getAsString()).getAsJsonObject();
        assertEquals("customers/customer-1/orchestrations/group-1/run-1/pipelines/pipeline-1/1234",
                stored.getAsJsonObject("execution_context").get("artifact_directory").getAsString());
        assertFalse(executionContext.has("artifact_directory"));
        assertEquals("job-exec-1", executionId);
        assertEquals("start_job", helper.methodName);
        assertFalse(helper.params.has("customer_id"));
        assertEquals("job-unit-1", helper.params.get("job_id").getAsString());
        assertEquals("group-exec-1", helper.params.get("parent_id").getAsString());
        assertEquals("test", helper.params.get("runtime_env").getAsString());
        assertEquals("project-1", helper.params.get("project_id").getAsString());
        JsonObject customJson = JsonParser.parseString(
                helper.params.get("custom_json_object").getAsString()).getAsJsonObject();
        JsonObject actor = customJson.getAsJsonObject("actor");
        assertEquals("service-principal-1", actor.get("principal_id").getAsString());
        assertEquals("service-principal-1", actor.get("user_id").getAsString());
        assertEquals(
                "DOCKER",
                customJson.getAsJsonObject("execution_context").get("provider").getAsString());
        assertEquals(
                "abc123",
                customJson.getAsJsonObject("execution_context").get("artifact_sha256").getAsString());
    }

    @Test
    void startJobKeepsDeprecatedServiceUserIdAsPrincipalFallback() throws Exception {
        Environment.put("EA_PERCH_RUNTIME_ENV", "test");
        Environment.put("EA_EVENT_MANAGER_SERVICE_USER_ID", "service-user-1");
        CapturingPerchHelper helper = new CapturingPerchHelper();

        helper.startJob(new ServiceCall(), null, "job-unit-1", "group-exec-1");

        JsonObject customJson = JsonParser.parseString(
                helper.params.get("custom_json_object").getAsString()).getAsJsonObject();
        JsonObject actor = customJson.getAsJsonObject("actor");
        assertEquals("service-user-1", actor.get("principal_id").getAsString());
        assertEquals("service-user-1", actor.get("user_id").getAsString());
    }

    @Test
    void startGroupEnablesDisabledGroupThroughPerchHelper() throws Exception {
        Environment.put("EA_PERCH_RUNTIME_ENV", "dev");
        RetryingGroupPerchHelper helper = new RetryingGroupPerchHelper();

        String executionId = helper.startGroup(new ServiceCall(), null, "group-unit-1");

        assertEquals("group-exec-1", executionId);
        assertEquals(List.of("start_group", "get_group", "update_group", "start_group"), helper.methodNames);
        JsonObject update = helper.params.get(2);
        assertEquals("group-unit-1", update.get("group_id").getAsString());
        assertEquals("Customer Pipeline Group", update.get("name").getAsString());
        assertEquals(PerchHelper.APPLICATION_DITTOE, update.get("application_name").getAsString());
        assertEquals(PerchHelper.SYSTEM_EVERYARROW, update.get("system_name").getAsString());
        assertEquals("dev", update.get("environment").getAsString());
        assertEquals(true, update.get("enabled").getAsBoolean());
    }

    private static final class CapturingPerchHelper extends PerchHelper {
        private String methodName;
        private JsonObject params;

        @Override
        protected JsonElement execute(ServiceCall call, String methodName, JsonObject params) {
            this.methodName = methodName;
            this.params = params;
            JsonObject result = new JsonObject();
            result.addProperty("job_execution_id", "job-exec-1");
            return result;
        }
    }

    private static final class RetryingGroupPerchHelper extends PerchHelper {
        private final List<String> methodNames = new ArrayList<>();
        private final List<JsonObject> params = new ArrayList<>();
        private int startAttempts;

        @Override
        protected JsonElement execute(ServiceCall call, String methodName, JsonObject params) {
            methodNames.add(methodName);
            this.params.add(params.deepCopy());

            JsonObject result = new JsonObject();
            switch (methodName) {
                case "start_group" -> {
                    startAttempts++;
                    if (startAttempts == 1) {
                        result.addProperty("error", "Group is not enabled.");
                    } else {
                        result.addProperty("group_execution_id", "group-exec-1");
                    }
                }
                case "get_group" -> {
                    result.addProperty("group_id", "group-unit-1");
                    result.addProperty("name", "Customer Pipeline Group");
                    result.addProperty("application_name", "TAP");
                    result.addProperty("system_name", "TAP");
                    result.addProperty("description", "Pipeline group");
                    result.addProperty("environment", "dev");
                }
                case "update_group" -> result.addProperty("success", true);
                default -> throw new IllegalArgumentException("Unexpected method " + methodName);
            }
            return result;
        }
    }
}
