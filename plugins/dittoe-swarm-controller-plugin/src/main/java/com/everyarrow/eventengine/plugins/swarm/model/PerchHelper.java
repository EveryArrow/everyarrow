package com.everyarrow.eventengine.plugins.swarm.model;

import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

public class PerchHelper {
    public static final String APPLICATION_DITTOE = "DITTOE";
    public static final String SYSTEM_EVERYARROW = "EveryArrow";

    private static final Logger log = LoggerFactory.getLogger(PerchHelper.class);
    private static final String PERCH_REGISTRY_FOLDER = "perch";
    private static final String PROJECT_ID_METADATA = "project.id";

    public record UnitMetadata(String applicationName, String systemName, String description) {
    }

    public String customerId(ServiceCall call) {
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

    public String findGroupByName(ServiceCall call, String customerId, String groupName) throws Exception {
        JsonObject found = getGroupByName(call, customerId, groupName);
        return text(found, "group_id");
    }

    public JsonObject getGroupByName(ServiceCall call, String customerId, String groupName) throws Exception {
        JsonObject params = unitLookupParams(customerId);
        params.addProperty("group_name", groupName);
        return executeObject(call, "get_group_by_name", params);
    }

    public JsonObject getGroup(ServiceCall call, String customerId, String groupUnitId) throws Exception {
        JsonObject params = unitLookupParams(customerId);
        params.addProperty("group_id", groupUnitId);
        return executeObject(call, "get_group", params);
    }

    public JsonObject getJob(ServiceCall call, String customerId, String jobUnitId) throws Exception {
        JsonObject params = unitLookupParams(customerId);
        params.addProperty("job_id", jobUnitId);
        return executeObject(call, "get_job", params);
    }

    public String resolveOrCreateGroup(ServiceCall call, String customerId, String groupName, UnitMetadata metadata) throws Exception {
        String existing = findGroupByName(call, customerId, groupName);
        if (!isBlank(existing)) {
            return existing;
        }

        JsonObject create = unitCreateParams(customerId, groupName, metadata);
        return requiredString(executeObject(call, "create_group", create), "group_id");
    }

    public String resolveOrCreateJob(
            ServiceCall call,
            String customerId,
            String groupUnitId,
            String jobName,
            UnitMetadata metadata) throws Exception {
        JsonObject params = unitLookupParams(customerId);
        params.addProperty("job_name", jobName);
        if (!isBlank(groupUnitId)) {
            params.addProperty("group_id", groupUnitId);
        }
        try {
            JsonObject found = executeObject(call, "get_job_by_name", params);
            String existing = text(found, "job_id");
            if (!isBlank(existing)) {
                return existing;
            }
        } catch (Exception ignored) {
        }

        JsonObject create = unitCreateParams(customerId, jobName, metadata);
        if (!isBlank(groupUnitId)) {
            create.addProperty("group_id", groupUnitId);
        }
        return requiredString(executeObject(call, "create_job", create), "job_id");
    }

    public String resolveOrCreateStandaloneJob(
            ServiceCall call,
            String customerId,
            String jobName,
            UnitMetadata metadata) throws Exception {
        return resolveOrCreateJob(call, customerId, null, jobName, metadata);
    }

    public String resolveOrCreateTask(
            ServiceCall call,
            String customerId,
            String jobUnitId,
            String taskName,
            UnitMetadata metadata) throws Exception {
        JsonObject params = unitLookupParams(customerId);
        params.addProperty("task_name", taskName);
        params.addProperty("job_id", jobUnitId);
        try {
            JsonObject found = executeObject(call, "get_task_by_name", params);
            String existing = text(found, "task_id");
            if (!isBlank(existing)) {
                return existing;
            }
        } catch (Exception ignored) {
        }

        JsonObject create = unitCreateParams(customerId, taskName, metadata);
        create.addProperty("job_id", jobUnitId);
        return requiredString(executeObject(call, "create_task", create), "task_id");
    }

    public String instrumentUnitIdForExecution(ServiceCall call, String customerId, String executionId) throws Exception {
        JsonObject params = unitLookupParams(customerId);
        JsonArray ids = new JsonArray();
        ids.add(executionId);
        params.add("ids", ids);
        JsonObject execution = firstObject(execute(call, "get_instrument_executions", params));
        return requiredString(execution, "instrument_unit_id");
    }

    public JsonObject executionContextForExecution(
            ServiceCall call,
            String customerId,
            String executionId) throws Exception {
        JsonObject params = unitLookupParams(customerId);
        JsonArray ids = new JsonArray();
        ids.add(executionId);
        params.add("ids", ids);
        JsonObject execution = firstObject(execute(call, "get_instrument_executions", params));
        if (!execution.has("custom_json_object") || execution.get("custom_json_object").isJsonNull()) {
            return new JsonObject();
        }
        JsonElement custom = execution.get("custom_json_object");
        if (custom.isJsonPrimitive()) {
            custom = JsonParser.parseString(custom.getAsString());
        }
        if (!custom.isJsonObject()) {
            return new JsonObject();
        }
        JsonObject metadata = custom.getAsJsonObject();
        return metadata.has("execution_context") && metadata.get("execution_context").isJsonObject()
                ? metadata.getAsJsonObject("execution_context").deepCopy()
                : new JsonObject();
    }

    public String startGroup(ServiceCall call, String customerId, String groupUnitId) throws Exception {
        JsonObject params = startParams(call, customerId, "group_id", groupUnitId, null);
        JsonObject result;
        try {
            result = executeObject(call, "start_group", params);
        } catch (Exception ex) {
            if (!isDisabledGroupError(ex.getMessage())) {
                throw ex;
            }
            enableGroup(call, customerId, groupUnitId);
            result = executeObject(call, "start_group", params);
        }

        String executionId = text(result, "group_execution_id");
        if (!isBlank(executionId)) {
            return executionId;
        }
        if (isDisabledGroupError(text(result, "error", "message"))) {
            enableGroup(call, customerId, groupUnitId);
            return requiredString(executeObject(call, "start_group", params), "group_execution_id");
        }
        return requiredString(result, "group_execution_id");
    }

    public String startJob(ServiceCall call, String customerId, String jobUnitId, String parentExecutionId) throws Exception {
        return startJob(call, customerId, jobUnitId, parentExecutionId, null);
    }

    public String startJob(ServiceCall call, String customerId, String jobUnitId, String parentExecutionId,
                           String artifactDirectory) throws Exception {
        JsonObject params = startParams(call, customerId, "job_id", jobUnitId, parentExecutionId);
        if (artifactDirectory != null) {
            JsonObject custom = JsonParser.parseString(params.get("custom_json_object").getAsString()).getAsJsonObject();
            JsonObject context = custom.has("execution_context")
                    ? custom.getAsJsonObject("execution_context") : new JsonObject();
            context.addProperty("artifact_directory", artifactDirectory);
            custom.add("execution_context", context);
            params.addProperty("custom_json_object", custom.toString());
        }
        return requiredString(executeObject(call, "start_job", params), "job_execution_id");
    }

    public String startTask(ServiceCall call, String customerId, String taskUnitId, String parentJobExecutionId) throws Exception {
        return requiredString(executeObject(call, "start_task", startParams(call, customerId, "task_id", taskUnitId, parentJobExecutionId)),
                "task_execution_id");
    }

    public void endGroup(ServiceCall call, String groupExecutionId, Exception failure) throws Exception {
        executeObject(call, "end_group", endParams("group_execution_id", groupExecutionId, failure));
    }

    public void endJob(ServiceCall call, String jobExecutionId, Exception failure) throws Exception {
        executeObject(call, "end_job", endParams("job_execution_id", jobExecutionId, failure));
    }

    public void endTask(ServiceCall call, String taskExecutionId, Exception failure) throws Exception {
        executeObject(call, "end_task", endParams("task_execution_id", taskExecutionId, failure));
    }

    protected JsonElement execute(ServiceCall call, String methodName, JsonObject params) throws Exception {
        if (call == null) {
            throw new IllegalArgumentException("ServiceCall is required for Perch tracking");
        }

        Object priorPerch = call.getMetadata().put(InternalCallMetadata.PERCH_LIFECYCLE_CALL, true);
        Object priorSecurity = call.getMetadata().put(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        try {
            return call.execute(PERCH_REGISTRY_FOLDER, methodName, params);
        } finally {
            restoreMetadata(call, InternalCallMetadata.PERCH_LIFECYCLE_CALL, priorPerch);
            restoreMetadata(call, SecurityHook.INTERNAL_SECURITY_CALL_METADATA, priorSecurity);
        }
    }

    protected JsonObject executeObject(ServiceCall call, String methodName, JsonObject params) throws Exception {
        JsonElement result = execute(call, methodName, params);
        if (result == null || result.isJsonNull()) {
            return new JsonObject();
        }
        if (result.isJsonObject()) {
            return result.getAsJsonObject();
        }
        if (result.isJsonPrimitive()) {
            return JsonParser.parseString(result.getAsString()).getAsJsonObject();
        }
        return firstObject(result);
    }

    private void enableGroup(ServiceCall call, String customerId, String groupUnitId) throws Exception {
        JsonObject group = getGroup(call, customerId, groupUnitId);
        JsonObject update = unitLookupParams(customerId);
        update.addProperty("group_id", groupUnitId);
        update.addProperty("enabled", true);
        update.addProperty("name", requiredString(group, "name"));
        update.addProperty("application_name", APPLICATION_DITTOE);
        update.addProperty("system_name", SYSTEM_EVERYARROW);
        update.addProperty("description", text(group, "description"));
        update.addProperty("environment", defaultIfBlank(text(group, "environment"), runtimeEnvironment()));
        executeObject(call, "update_group", update);
    }

    private JsonObject unitLookupParams(String customerId) {
        JsonObject params = new JsonObject();
        if (!isBlank(customerId)) {
            params.addProperty("customer_id", customerId.trim());
        }
        return params;
    }

    private JsonObject unitCreateParams(String customerId, String name, UnitMetadata metadata) {
        JsonObject params = unitLookupParams(customerId);
        params.addProperty("name", name);
        params.addProperty("application_name", metadata.applicationName());
        params.addProperty("system_name", metadata.systemName());
        params.addProperty("description", metadata.description());
        params.addProperty("environment", runtimeEnvironment());
        params.addProperty("enabled", true);
        return params;
    }

    private JsonObject startParams(
            ServiceCall call,
            String customerId,
            String unitIdField,
            String unitId,
            String parentExecutionId) {
        JsonObject params = unitLookupParams(customerId);
        params.addProperty(unitIdField, unitId);
        params.addProperty("runtime_env", runtimeEnvironment());
        params.addProperty("custom_json_object", customJsonObject(call).toString());
        String projectId = projectId(call);
        if (!isBlank(projectId)) {
            params.addProperty("project_id", projectId);
        }
        if (!isBlank(parentExecutionId)) {
            params.addProperty("parent_id", parentExecutionId);
        }
        return params;
    }

    private String projectId(ServiceCall call) {
        if (call == null) {
            return null;
        }
        String metadataProjectId = textValue(call.getMetadata(PROJECT_ID_METADATA));
        if (isBlank(metadataProjectId)) {
            metadataProjectId = textValue(call.getMetadata("project_id"));
        }
        String parameterProjectId = text(call.getParams(), "project_id");
        if (!isBlank(metadataProjectId)
                && !isBlank(parameterProjectId)
                && !metadataProjectId.equals(parameterProjectId)) {
            throw new IllegalArgumentException("Conflicting project_id in ServiceCall metadata and parameters");
        }
        return isBlank(metadataProjectId) ? parameterProjectId : metadataProjectId;
    }

    private String textValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private JsonObject customJsonObject(ServiceCall call) {
        JsonObject customJson = new JsonObject();
        JsonObject actor = new JsonObject();
        String customerId = customerId(call);
        if (!isBlank(customerId)) {
            actor.addProperty("customer_id", customerId.trim());
        }
        if (call != null && call.getSecurityContext() != null) {
            String principalId = securityContextValue(call.getSecurityContext(), "getPrincipalId");
            if (!isBlank(principalId)) {
                addActorPrincipal(actor, principalId);
            } else {
                String legacyUserId = securityContextValue(call.getSecurityContext(), "getUserId");
                if (!isBlank(legacyUserId)) {
                    log.warn("[swarm-perch] Using deprecated security context user id as principal_id fallback");
                    addActorPrincipal(actor, legacyUserId);
                }
            }
        }

        String configuredPrincipalId = Environment.getInstance().get("EA_EVENT_MANAGER_SERVICE_PRINCIPAL_ID", "");
        if (!actor.has("principal_id") && !isBlank(configuredPrincipalId)) {
            addActorPrincipal(actor, configuredPrincipalId);
        }
        String configuredUserId = Environment.getInstance().get("EA_EVENT_MANAGER_SERVICE_USER_ID", "");
        if (!actor.has("principal_id") && !isBlank(configuredUserId)) {
            log.warn("[swarm-perch] Using deprecated EA_EVENT_MANAGER_SERVICE_USER_ID as principal_id fallback; set EA_EVENT_MANAGER_SERVICE_PRINCIPAL_ID");
            addActorPrincipal(actor, configuredUserId);
        }
        if (actor.size() > 0) {
            customJson.add("actor", actor);
        }
        if (call != null && call.getParams() != null
                && call.getParams().has("execution_context")
                && call.getParams().get("execution_context").isJsonObject()) {
            customJson.add(
                    "execution_context",
                    call.getParams().getAsJsonObject("execution_context").deepCopy());
        }
        return customJson;
    }

    private void addActorPrincipal(JsonObject actor, String principalId) {
        if (isBlank(principalId)) {
            return;
        }
        String trimmed = principalId.trim();
        actor.addProperty("principal_id", trimmed);
        actor.addProperty("user_id", trimmed);
    }

    private String securityContextValue(Object securityContext, String getterName) {
        if (securityContext == null || getterName == null || getterName.isBlank()) {
            return null;
        }
        try {
            Object value = securityContext.getClass().getMethod(getterName).invoke(securityContext);
            return value instanceof String text && !text.isBlank() ? text : null;
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private JsonObject endParams(String executionIdField, String executionId, Exception failure) {
        JsonObject params = new JsonObject();
        params.addProperty(executionIdField, executionId);
        if (failure != null && failure.getMessage() != null) {
            params.addProperty("exception", failure.getMessage());
        }
        return params;
    }

    private String runtimeEnvironment() {
        String value = Environment.getInstance().get("EA_PERCH_RUNTIME_ENV");
        if (isBlank(value)) {
            throw new IllegalStateException("EA_PERCH_RUNTIME_ENV is required for Perch tracking");
        }
        return value;
    }

    private JsonObject firstObject(JsonElement result) {
        if (result == null || result.isJsonNull()) {
            return new JsonObject();
        }
        if (result.isJsonObject()) {
            JsonObject object = result.getAsJsonObject();
            if (object.has("data")) {
                return firstObject(object.get("data"));
            }
            if (object.has("result")) {
                return firstObject(object.get("result"));
            }
            return object;
        }
        if (result.isJsonArray() && result.getAsJsonArray().size() > 0) {
            JsonElement first = result.getAsJsonArray().get(0);
            return first.isJsonObject() ? first.getAsJsonObject() : new JsonObject();
        }
        return new JsonObject();
    }

    private String requiredString(JsonObject json, String key) {
        String value = text(json, key);
        if (isBlank(value)) {
            throw new IllegalStateException("Perch response missing " + key);
        }
        return value;
    }

    private boolean isDisabledGroupError(String message) {
        return message != null && message.toLowerCase(Locale.ROOT).contains("not enabled");
    }

    private String defaultIfBlank(String value, String fallback) {
        return isBlank(value) ? fallback : value;
    }

    private String text(JsonObject json, String... keys) {
        if (json == null || keys == null) {
            return null;
        }
        String direct = directText(json, keys);
        if (!isBlank(direct)) {
            return direct;
        }

        if (json.has("data")) {
            String nested = directText(firstObject(json.get("data")), keys);
            if (!isBlank(nested)) {
                return nested;
            }
        }
        if (json.has("result")) {
            String nested = directText(firstObject(json.get("result")), keys);
            if (!isBlank(nested)) {
                return nested;
            }
        }

        return null;
    }

    private String directText(JsonObject json, String... keys) {
        if (json == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key == null || !json.has(key) || json.get(key).isJsonNull()) {
                continue;
            }
            String value = json.get(key).getAsString();
            if (!isBlank(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private void restoreMetadata(ServiceCall call, String key, Object priorValue) {
        if (priorValue == null) {
            call.getMetadata().remove(key);
        } else {
            call.getMetadata().put(key, priorValue);
        }
    }
}
