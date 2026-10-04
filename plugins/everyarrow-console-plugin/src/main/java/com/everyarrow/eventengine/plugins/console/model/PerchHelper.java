package com.everyarrow.eventengine.plugins.console.model;

import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.function.Supplier;

public class PerchHelper {

    private static final String PERCH_SERVICE_PREFIX = "perch.telemetry.";
    private static final String SERVICE_API_KEY_CONFIG = "EA_EVENT_MANAGER_SERVICE_API_KEY";
    private static final String PROJECT_ID_METADATA = "project.id";
    private final Supplier<String> runtimeEnvironmentResolver;

    public PerchHelper() {
        this(() -> Environment.getInstance().get("EA_PERCH_RUNTIME_ENV"));
    }

    PerchHelper(Supplier<String> runtimeEnvironmentResolver) {
        this.runtimeEnvironmentResolver = runtimeEnvironmentResolver;
    }

    public String startStandaloneJob(
            ServiceCall call,
            String jobName,
            String applicationName,
            String systemName,
            String description) throws Exception {
        String customerId = customerId(call);
        String jobId = resolveOrCreateStandaloneJob(call, customerId, jobName, applicationName, systemName, description);

        JsonObject params = customerParams(customerId);
        params.addProperty("job_id", jobId);
        params.addProperty("runtime_env", runtimeEnvironment());
        params.addProperty("custom_json_object", customJsonObject(call).toString());
        addIfNotBlank(params, "project_id", projectId(call));

        return requiredString(executeObject(call, "start_job", params), "job_execution_id");
    }

    public void endJob(ServiceCall call, String jobExecutionId, Exception failure) throws Exception {
        JsonObject params = new JsonObject();
        params.addProperty("job_execution_id", requireText(jobExecutionId, "jobExecutionId"));
        if (failure != null && failure.getMessage() != null) {
            params.addProperty("exception", failure.getMessage());
        }
        executeObject(call, "end_job", params);
    }

    public JsonObject executeObject(ServiceCall call, String methodName, JsonObject params) throws Exception {
        JsonElement result = execute(call, methodName, params == null ? new JsonObject() : params);
        if (result == null || result.isJsonNull()) {
            return new JsonObject();
        }
        if (result.isJsonObject()) {
            return result.getAsJsonObject();
        }
        if (result.isJsonPrimitive()) {
            return JsonParser.parseString(result.getAsString()).getAsJsonObject();
        }
        JsonObject wrapped = new JsonObject();
        wrapped.add("data", result);
        return wrapped;
    }

    private String resolveOrCreateStandaloneJob(
            ServiceCall call,
            String customerId,
            String jobName,
            String applicationName,
            String systemName,
            String description) throws Exception {
        JsonObject lookup = customerParams(customerId);
        lookup.addProperty("job_name", jobName);
        try {
            String existing = text(executeObject(call, "get_job_by_name", lookup), "job_id");
            if (!isBlank(existing)) {
                return existing;
            }
        } catch (Exception ignored) {
        }

        JsonObject create = customerParams(customerId);
        create.addProperty("name", jobName);
        create.addProperty("application_name", applicationName);
        create.addProperty("system_name", systemName);
        create.addProperty("description", description);
        create.addProperty("environment", runtimeEnvironment());
        create.addProperty("enabled", true);
        return requiredString(executeObject(call, "create_job", create), "job_id");
    }

    private JsonElement execute(ServiceCall call, String methodName, JsonObject params) throws Exception {
        if (call == null) {
            throw new IllegalArgumentException("ServiceCall is required for Perch tracking");
        }
        if (call.getEngine() == null) {
            throw new IllegalArgumentException("ServiceCall engine is required for Perch tracking");
        }

        JsonObject safeParams = params == null ? new JsonObject() : params.deepCopy();
        safeParams.addProperty("_api_key", serviceWorkerApiKey());

        ServiceCall perchCall = new ServiceCall(call.getEngine());
        perchCall.setType(PERCH_SERVICE_PREFIX + methodName);
        perchCall.setParams(safeParams);
        perchCall.setSource(ServiceCallSource.INTERNAL);
        perchCall.putMetadata(InternalCallMetadata.PERCH_LIFECYCLE_CALL, true);
        perchCall.putMetadata("parent.serviceCallId", call.getId().toString());
        addProjectMetadata(perchCall, projectId(call));

        ServiceCallResponse response = call.getEngine().execute(perchCall);
        return response.getBody();
    }

    private String serviceWorkerApiKey() {
        return requireText(Environment.getInstance().get(SERVICE_API_KEY_CONFIG), SERVICE_API_KEY_CONFIG);
    }

    private String customerId(ServiceCall call) {
        if (call != null && call.getSecurityContext() != null && !isBlank(call.getSecurityContext().getCustomerId())) {
            return call.getSecurityContext().getCustomerId().trim();
        }
        if (call != null && call.getParams() != null && call.getParams().has("customer_id")
                && !call.getParams().get("customer_id").isJsonNull()) {
            String customerId = call.getParams().get("customer_id").getAsString();
            if (!isBlank(customerId)) {
                return customerId.trim();
            }
        }
        return null;
    }

    static String projectId(ServiceCall call) {
        if (call == null) {
            return null;
        }

        String metadataProjectId = firstNonBlank(
                metadataText(call, PROJECT_ID_METADATA),
                metadataText(call, "project_id"));
        String parameterProjectId = parameterText(call, "project_id");
        if (!isBlank(metadataProjectId)
                && !isBlank(parameterProjectId)
                && !metadataProjectId.equals(parameterProjectId)) {
            throw new IllegalArgumentException("Conflicting project_id in ServiceCall metadata and parameters");
        }
        return firstNonBlank(metadataProjectId, parameterProjectId);
    }

    private JsonObject customerParams(String customerId) {
        JsonObject params = new JsonObject();
        if (!isBlank(customerId)) {
            params.addProperty("customer_id", customerId.trim());
        }
        return params;
    }

    private JsonObject customJsonObject(ServiceCall call) {
        JsonObject customJson = new JsonObject();
        JsonObject actor = new JsonObject();
        String customerId = customerId(call);
        if (!isBlank(customerId)) {
            actor.addProperty("customer_id", customerId.trim());
        }
        String projectId = projectId(call);
        if (!isBlank(projectId)) {
            customJson.addProperty("projectId", projectId);
        }
        if (call != null && call.getSecurityContext() != null) {
            String principalId = securityContextValue(call.getSecurityContext(), "getPrincipalId");
            if (!isBlank(principalId)) {
                actor.addProperty("principal_id", principalId.trim());
            }
        }
        if (actor.size() > 0) {
            customJson.add("actor", actor);
        }
        return customJson;
    }

    private String securityContextValue(Object securityContext, String getterName) {
        if (securityContext == null || isBlank(getterName)) {
            return null;
        }
        try {
            Object value = securityContext.getClass().getMethod(getterName).invoke(securityContext);
            return value instanceof String text && !text.isBlank() ? text : null;
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private String runtimeEnvironment() {
        return requireText(runtimeEnvironmentResolver.get(), "EA_PERCH_RUNTIME_ENV");
    }

    private static String metadataText(ServiceCall call, String key) {
        Object value = call.getMetadata(key);
        return value == null || value.toString().isBlank() ? null : value.toString().trim();
    }

    private static String parameterText(ServiceCall call, String key) {
        if (call.getParams() == null || !call.getParams().has(key) || call.getParams().get(key).isJsonNull()) {
            return null;
        }
        String value = call.getParams().get(key).getAsString();
        return isBlank(value) ? null : value.trim();
    }

    private static String firstNonBlank(String primary, String fallback) {
        return isBlank(primary) ? fallback : primary;
    }

    private static void addProjectMetadata(ServiceCall call, String projectId) {
        if (!isBlank(projectId)) {
            call.putMetadata(PROJECT_ID_METADATA, projectId);
            call.putMetadata("project_id", projectId);
        }
    }

    private static void addIfNotBlank(JsonObject params, String key, String value) {
        if (!isBlank(value)) {
            params.addProperty(key, value.trim());
        }
    }

    private String requiredString(JsonObject json, String key) {
        String value = text(json, key);
        if (isBlank(value)) {
            throw new IllegalStateException("Perch response missing " + key);
        }
        return value;
    }

    private String requireText(String value, String name) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value.trim();
    }

    private String text(JsonObject json, String... keys) {
        if (json == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (json.has(key) && !json.get(key).isJsonNull()) {
                return json.get(key).getAsString();
            }
        }
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

}
