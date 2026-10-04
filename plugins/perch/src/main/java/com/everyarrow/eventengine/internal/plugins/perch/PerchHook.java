package com.everyarrow.eventengine.internal.plugins.perch;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.perch.PerchServiceContract;
import com.everyarrow.eventengine.core.hooks.ServiceHook;
import com.everyarrow.eventengine.core.hooks.PreHandlerLifecycleHook;
import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.plugins.LoadedPlugin;
import com.everyarrow.eventengine.core.services.runtime.EventManagerServiceIdentity;
import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.services.runtime.PerchRuntimeMetadata;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.eventengine.internal.plugins.perch.domain.PerchRegistryContract;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.util.Locale;
import java.util.Set;

/**
 * Perch lifecycle wrapper registered by the Perch plugin when that plugin is staged.
 */
public class PerchHook implements ServiceHook, PreHandlerLifecycleHook {

    public static final String INTERNAL_PERCH_CALL_METADATA = InternalCallMetadata.PERCH_LIFECYCLE_CALL;
    static final String EVERYARROW_SYSTEM_NAME = "EveryArrow";
    static final String EVENT_ENGINE_APPLICATION_NAME = "Event Engine";
    static final String DITTOE_APPLICATION_NAME = "DITTOE";
    static final String TRAFFIC_CLASSIFICATION_METADATA = "perch.trafficClassification";
    static final String PROJECT_ID_METADATA = "project.id";
    static final String CUSTOMER_WORKLOAD = "customer_workload";
    static final String PLATFORM_INTERNAL = "platform_internal";
    static final String UNCLASSIFIED = "unclassified";

    private static final String LIFECYCLE_CONTEXT_METADATA = "perch.lifecycleContext";
    private static final String PERCH_PLUGIN_ID = "perch";
    private static final Set<String> UNTRACKED_INFRASTRUCTURE_SERVICE_TYPES = Set.of(
            SecurityServiceContract.RESOLVE_PRINCIPAL,
            SecurityServiceContract.RESOLVE_CUSTOMER_SCOPE,
            SecurityServiceContract.API_KEY_CREATE,
            SecurityServiceContract.API_KEY_LIST_BY_PRINCIPAL,
            SecurityServiceContract.API_KEY_SELECT_BY_HASH,
            SecurityServiceContract.API_KEY_DELETE,
            SecurityServiceContract.AUTHORIZE_SERVICE_CALL,
            SecurityServiceContract.CHECK_EVERYARROW_ADMIN_ACCESS,
            SecurityServiceContract.CHECK_API_KEY_ACCESS,
            SecurityServiceContract.CHECK_USER_ACCESS,
            SecurityServiceContract.CACHE_INVALIDATE,
            "demo.webhook.event",
            "console_query_dispatch",
            "console_event_dispatch",
            "foundry_query_dispatch",
            "foundry_event_dispatch",
            "swarm.command.dispatch",
            "connector.get_protected_fields",
            "healthCheck",
            "readyCheck",
            "readyDetails"
    );

    private final Engine engine;
    private final PerchRegistryClient perchClient;
    private final RuntimeEnvironmentResolver unitEnvironmentResolver;
    private final RuntimeEnvironmentResolver runtimeEnvironmentResolver;
    private final boolean requireLoadedPlatformPlugin;

    public PerchHook(Engine engine) {
        this(engine,
                new ServiceCallPerchRegistryClient(engine),
                PerchHook::unitEnvironment,
                PerchHook::runtimeEnvironment,
                true);
    }

    PerchHook(Engine engine,
              PerchRegistryClient perchClient,
              RuntimeEnvironmentResolver runtimeEnvironmentResolver) {
        this(engine, perchClient, runtimeEnvironmentResolver, runtimeEnvironmentResolver, false);
    }

    PerchHook(Engine engine,
              PerchRegistryClient perchClient,
              RuntimeEnvironmentResolver unitEnvironmentResolver,
              RuntimeEnvironmentResolver runtimeEnvironmentResolver) {
        this(engine, perchClient, unitEnvironmentResolver, runtimeEnvironmentResolver, false);
    }

    private PerchHook(Engine engine,
                      PerchRegistryClient perchClient,
                      RuntimeEnvironmentResolver unitEnvironmentResolver,
                      RuntimeEnvironmentResolver runtimeEnvironmentResolver,
                      boolean requireLoadedPlatformPlugin) {
        this.engine = engine;
        this.perchClient = perchClient;
        this.unitEnvironmentResolver = unitEnvironmentResolver;
        this.runtimeEnvironmentResolver = runtimeEnvironmentResolver;
        this.requireLoadedPlatformPlugin = requireLoadedPlatformPlugin;
    }

    @Override
    public void beforeHandlerResolution(ServiceCall call) throws Exception {
        if (!shouldTrack(call)) {
            return;
        }

        ServiceCallDefinition def = engine.getRegistry().getDefinition(call.getType());
        if (def == null) {
            return;
        }
        CallableRole role = resolveRole(def);
        if (role == CallableRole.NONE) {
            return;
        }

        LifecycleContext context = new LifecycleContext(
                call,
                def,
                role,
                resolveSecurityCustomerId(call),
                resolveProjectId(call),
                resolveUnitEnvironment(),
                resolveRuntimeEnvironment(call));
        call.putMetadata(LIFECYCLE_CONTEXT_METADATA, context);

        if (role == CallableRole.PROCESSOR) {
            startProcessor(call, context);
        } else if (role == CallableRole.ACTION) {
            startAction(call, context);
        } else if (role == CallableRole.SERVICE_CALL) {
            startServiceCall(call, context);
        }

        publishResolvedMetadata(call, context);
    }

    @Override
    public void before(ServiceCall call) {
        // Perch has already established its lifecycle before handler resolution.
    }

    @Override
    public void after(ServiceCall call, Object result) throws Exception {
        LifecycleContext context = lifecycleContext(call);
        if (context == null) {
            return;
        }

        endStartedExecutions(call, context, null);
        if (result instanceof JsonObject jsonObject) {
            jsonObject.add("perch", PerchRuntimeMetadata.toJson(call));
        }
    }

    @Override
    public void onException(ServiceCall call, Exception ex) throws Exception {
        LifecycleContext context = lifecycleContext(call);
        if (context == null) {
            return;
        }

        endStartedExecutions(call, context, ex);
    }

    private boolean shouldTrack(ServiceCall call) {
        // Security owns the mandatory durable audit for delegation. Perch worker calls
        // cannot safely preserve delegated authorization and are not submitted.
        if (call != null && call.getSecurityContext() != null
                && (call.getSecurityContext().getImpersonationSessionId() != null
                    || call.getSecurityContext().getImpersonationControlResult() != null)) return false;
        if (call == null || engine == null || engine.getRegistry() == null || perchClient == null) {
            return false;
        }
        if (com.everyarrow.eventengine.core.hooks.InstallationAuthorizationHook.isControlCall(call)) return false;
        if (isInternalPerchCall(call)) {
            return false;
        }
        if (requireLoadedPlatformPlugin && !isPlatformPluginActive()) {
            return false;
        }
        if (isBlank(runtimeEnvironmentResolver == null ? null : runtimeEnvironmentResolver.get())) {
            return false;
        }

        String type = call.getType();
        if (isBlank(type)) {
            return false;
        }
        if (UNTRACKED_INFRASTRUCTURE_SERVICE_TYPES.contains(type)) {
            return false;
        }
        if (type.startsWith("dittoe_swarm.pipeline.")) {
            return false;
        }
        if (type.startsWith(PerchServiceContract.SERVICE_PREFIX + ".")
                || type.startsWith(PerchServiceContract.SERVICE_PREFIX + ".")) {
            return false;
        }

        ServiceCallDefinition def = engine.getRegistry().getDefinition(type);
        if (def == null) {
            return false;
        }
        // Lifecycle tracking precedes lazy handler resolution. Read the selected
        // registry definition so activation credentials never enter Perch records.
        if (com.everyarrow.eventengine.core.hooks.InstallationAuthorizationHook.isControlDefinition(def)) {
            return false;
        }
        if (def.getSource() != null) {
            String definitionSource = def.getSource().toLowerCase(Locale.ROOT);
            if (definitionSource.startsWith("plugin:perch")) {
                return false;
            }
        }

        if (def.getSource() != null && def.getSource().toLowerCase(Locale.ROOT).startsWith("plugin:perch")) {
            return false;
        }

        return true;
    }

    private boolean isPlatformPluginActive() {
        if (engine == null || engine.getPluginManager() == null) {
            return false;
        }

        return engine.getPluginManager()
                .getLoadedPlugin(PERCH_PLUGIN_ID)
                .filter(this::isPluginNotDown)
                .isPresent();
    }

    private boolean isPluginNotDown(LoadedPlugin plugin) {
        return plugin != null && plugin.getHealthResult()
                .map(result -> !result.isDown())
                .orElse(true);
    }

    private boolean isInternalPerchCall(ServiceCall call) {
        Object marker = call.getMetadata(INTERNAL_PERCH_CALL_METADATA);
        return Boolean.TRUE.equals(marker) || "true".equalsIgnoreCase(stringValue(marker));
    }

    private CallableRole resolveRole(ServiceCallDefinition def) {
        String className = firstNonBlank(def.getHandlerClass(), def.getClassName());
        if (className == null) {
            return CallableRole.NONE;
        }
        if (className.contains(".processors.")) {
            return CallableRole.PROCESSOR;
        }
        if (className.contains(".actions.")) {
            return CallableRole.ACTION;
        }
        return CallableRole.SERVICE_CALL;
    }

    private void startProcessor(ServiceCall call, LifecycleContext context) throws Exception {
        String groupExecutionId = metadataString(call, PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID);
        String groupUnitId;

        if (isBlank(groupExecutionId)) {
            groupUnitId = resolveOrCreateGroup(call, context);
            groupExecutionId = startGroup(call, context, groupUnitId);
            context.startedGroupExecution = true;
        } else {
            groupUnitId = resolveExecutionUnitId(call, context, groupExecutionId);
        }

        String jobUnitId = resolveOrCreateJob(call, context, groupUnitId);
        String jobExecutionId = startJob(call, context, jobUnitId, groupExecutionId);

        context.groupExecutionId = groupExecutionId;
        context.jobExecutionId = jobExecutionId;
        context.startedJobExecution = true;
    }

    private void startAction(ServiceCall call, LifecycleContext context) throws Exception {
        String jobExecutionId = metadataString(call, PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID);

        if (!isBlank(jobExecutionId)) {
            String jobUnitId = resolveExecutionUnitId(call, context, jobExecutionId);
            String taskUnitId = resolveOrCreateTask(call, context, jobUnitId);
            String taskExecutionId = startTask(call, context, taskUnitId, jobExecutionId);

            context.jobExecutionId = jobExecutionId;
            context.taskExecutionId = taskExecutionId;
            context.startedTaskExecution = true;
            return;
        }

        String jobUnitId = resolveOrCreateJob(call, context, null);
        jobExecutionId = startJob(call, context, jobUnitId, null);

        context.jobExecutionId = jobExecutionId;
        context.startedJobExecution = true;
    }

    private void startServiceCall(ServiceCall call, LifecycleContext context) throws Exception {
        String groupExecutionId = metadataString(call, PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID);
        String groupUnitId = isBlank(groupExecutionId)
                ? null
                : resolveExecutionUnitId(call, context, groupExecutionId);

        String jobUnitId = resolveOrCreateJob(call, context, groupUnitId);
        String jobExecutionId = startJob(call, context, jobUnitId, groupExecutionId);

        context.groupExecutionId = groupExecutionId;
        context.jobExecutionId = jobExecutionId;
        context.startedJobExecution = true;
    }

    private String resolveOrCreateGroup(ServiceCall call, LifecycleContext context) throws Exception {
        JsonObject lookupParams = new JsonObject();
        lookupParams.addProperty("group_name", context.groupName);
        lookupParams.addProperty("application_name", context.applicationName);
        lookupParams.addProperty("environment", context.unitEnvironment);
        addIfNotBlank(lookupParams, "customer_id", context.customerId);

        String existing = idFromObject(executeObject(call, "get_group_by_name", lookupParams), "group_id");
        if (!isBlank(existing)) {
            synchronizeUnitMetadata(call, "update_group", "group_id", existing, context, context.groupName);
            return existing;
        }

        JsonObject createParams = unitParams(context, context.groupName);
        String created = idFromObject(executeObject(call, "create_group", createParams), "group_id");
        if (isBlank(created)) {
            throw new IllegalStateException("Perch group could not be resolved or created for " + call.getType());
        }
        return created;
    }

    private String resolveOrCreateJob(ServiceCall call, LifecycleContext context, String groupUnitId) throws Exception {
        JsonObject lookupParams = new JsonObject();
        lookupParams.addProperty("job_name", context.jobName);
        addIfNotBlank(lookupParams, "customer_id", context.customerId);
        addNullable(lookupParams, "group_id", groupUnitId);

        String existing = idFromObject(executeObject(call, "get_job_by_name", lookupParams), "job_id");
        if (!isBlank(existing)) {
            synchronizeUnitMetadata(call, "update_job", "job_id", existing, context, context.jobName);
            return existing;
        }

        JsonObject createParams = unitParams(context, context.jobName);
        addNullable(createParams, "group_id", groupUnitId);
        String created = idFromObject(executeObject(call, "create_job", createParams), "job_id");
        if (isBlank(created)) {
            throw new IllegalStateException("Perch job could not be resolved or created for " + call.getType());
        }
        return created;
    }

    private void synchronizeUnitMetadata(ServiceCall call,
                                         String updateMethod,
                                         String idParameter,
                                         String unitId,
                                         LifecycleContext context,
                                         String unitName) throws Exception {
        JsonObject params = unitParams(context, unitName);
        params.addProperty(idParameter, unitId);
        executeObject(call, updateMethod, params);
    }

    private String resolveOrCreateTask(ServiceCall call, LifecycleContext context, String jobUnitId) throws Exception {
        JsonObject lookupParams = new JsonObject();
        lookupParams.addProperty("task_name", context.taskName);
        addIfNotBlank(lookupParams, "customer_id", context.customerId);
        addNullable(lookupParams, "job_id", jobUnitId);

        String existing = idFromObject(executeObject(call, "get_task_by_name", lookupParams), "task_id");
        if (!isBlank(existing)) {
            return existing;
        }

        JsonObject createParams = unitParams(context, context.taskName);
        addNullable(createParams, "job_id", jobUnitId);
        String created = idFromObject(executeObject(call, "create_task", createParams), "task_id");
        if (isBlank(created)) {
            throw new IllegalStateException("Perch task could not be resolved or created for " + call.getType());
        }
        return created;
    }

    private String startGroup(ServiceCall call, LifecycleContext context, String groupUnitId) throws Exception {
        JsonObject params = startParams(context);
        params.addProperty("group_id", groupUnitId);
        String id = idFromObject(executeObject(call, "start_group", params), "group_execution_id");
        if (isBlank(id)) {
            throw new IllegalStateException("Perch group execution could not be started for " + call.getType());
        }
        return id;
    }

    private String startJob(ServiceCall call,
                            LifecycleContext context,
                            String jobUnitId,
                            String parentExecutionId) throws Exception {
        JsonObject params = startParams(context);
        params.addProperty("job_id", jobUnitId);
        addNullable(params, "parent_id", parentExecutionId);

        String id = idFromObject(executeObject(call, "start_job", params), "job_execution_id");
        if (isBlank(id)) {
            throw new IllegalStateException("Perch job execution could not be started for " + call.getType());
        }
        return id;
    }

    private String startTask(ServiceCall call,
                             LifecycleContext context,
                             String taskUnitId,
                             String parentExecutionId) throws Exception {
        JsonObject params = startParams(context);
        params.addProperty("task_id", taskUnitId);
        params.addProperty("parent_id", parentExecutionId);

        String id = idFromObject(executeObject(call, "start_task", params), "task_execution_id");
        if (isBlank(id)) {
            throw new IllegalStateException("Perch task execution could not be started for " + call.getType());
        }
        return id;
    }

    private String resolveExecutionUnitId(ServiceCall call,
                                          LifecycleContext context,
                                          String executionId) throws Exception {
        JsonObject params = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(executionId);
        params.add("ids", ids);
        addIfNotBlank(params, "customer_id", context.customerId);

        JsonElement result = perchClient.execute(call, "get_instrument_executions", params);
        JsonObject execution = firstExecutionObject(result);
        String unitId = idFromObject(execution, "instrument_unit_id");
        if (isBlank(unitId)) {
            throw new IllegalStateException("Perch execution unit could not be resolved for execution " + executionId);
        }
        return unitId;
    }

    private void endStartedExecutions(ServiceCall call,
                                      LifecycleContext context,
                                      Exception failure) throws Exception {
        String exception = failure == null ? null : failure.getMessage();

        if (context.startedTaskExecution && !isBlank(context.taskExecutionId)) {
            JsonObject params = new JsonObject();
            params.addProperty("task_execution_id", context.taskExecutionId);
            addNullable(params, "exception", exception);
            perchClient.execute(call, "end_task", params);
            context.startedTaskExecution = false;
        }

        if (context.startedJobExecution && !isBlank(context.jobExecutionId)) {
            JsonObject params = new JsonObject();
            params.addProperty("job_execution_id", context.jobExecutionId);
            addNullable(params, "exception", exception);
            perchClient.execute(call, "end_job", params);
            context.startedJobExecution = false;
        }

        if (context.startedGroupExecution && !isBlank(context.groupExecutionId)) {
            JsonObject params = new JsonObject();
            params.addProperty("group_execution_id", context.groupExecutionId);
            addNullable(params, "exception", exception);
            perchClient.execute(call, "end_group", params);
            context.startedGroupExecution = false;
        }
    }

    private JsonObject executeObject(ServiceCall call, String methodName, JsonObject params) throws Exception {
        JsonElement result = perchClient.execute(call, methodName, params);
        if (result == null || result.isJsonNull()) {
            return new JsonObject();
        }
        if (result.isJsonObject()) {
            return result.getAsJsonObject();
        }

        JsonObject wrapper = new JsonObject();
        wrapper.add("data", result);
        return wrapper;
    }

    private JsonObject unitParams(LifecycleContext context, String name) {
        JsonObject params = new JsonObject();
        params.addProperty("name", name);
        addIfNotBlank(params, "customer_id", context.customerId);
        params.addProperty("application_name", context.applicationName);
        params.addProperty("system_name", context.systemName);
        params.addProperty("description", context.description);
        params.addProperty("environment", context.unitEnvironment);
        params.addProperty("enabled", true);
        return params;
    }

    private JsonObject startParams(LifecycleContext context) {
        JsonObject params = new JsonObject();
        params.addProperty("runtime_env", context.runtimeEnvironment);
        params.addProperty("custom_json_object", context.customJson.toString());
        params.addProperty("traffic_classification", context.trafficClassification);
        addIfNotBlank(params, "project_id", context.projectId);
        return params;
    }

    static String trafficClassification(ServiceCall call) {
        if (call == null) {
            return UNCLASSIFIED;
        }

        Object explicitClassification = call.getMetadata(TRAFFIC_CLASSIFICATION_METADATA);
        if (explicitClassification instanceof String value) {
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            if (CUSTOMER_WORKLOAD.equals(normalized)
                    || PLATFORM_INTERNAL.equals(normalized)
                    || UNCLASSIFIED.equals(normalized)) {
                return normalized;
            }
        }

        ServiceCallSource source = call.getSource();
        if (source == null) {
            return UNCLASSIFIED;
        }
        return source == ServiceCallSource.INTERNAL ? UNCLASSIFIED : CUSTOMER_WORKLOAD;
    }

    private void publishResolvedMetadata(ServiceCall call, LifecycleContext context) {
        if (!isBlank(context.groupExecutionId)) {
            call.putMetadata(PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID, context.groupExecutionId);
        }
        if (!isBlank(context.jobExecutionId)) {
            call.putMetadata(PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID, context.jobExecutionId);
        }
        if (!isBlank(context.taskExecutionId)) {
            call.putMetadata(PerchRuntimeMetadata.TASK_EXECUTION_INSTANCE_ID, context.taskExecutionId);
        }
    }

    private JsonObject firstExecutionObject(JsonElement result) {
        if (result == null || result.isJsonNull()) {
            return new JsonObject();
        }
        if (result.isJsonArray() && !result.getAsJsonArray().isEmpty()) {
            JsonElement first = result.getAsJsonArray().get(0);
            return first != null && first.isJsonObject() ? first.getAsJsonObject() : new JsonObject();
        }
        if (result.isJsonObject()) {
            JsonObject object = result.getAsJsonObject();
            if (object.has("data") && object.get("data").isJsonArray() && !object.getAsJsonArray("data").isEmpty()) {
                JsonElement first = object.getAsJsonArray("data").get(0);
                return first != null && first.isJsonObject() ? first.getAsJsonObject() : new JsonObject();
            }
            return object;
        }
        return new JsonObject();
    }

    private LifecycleContext lifecycleContext(ServiceCall call) {
        if (call == null) {
            return null;
        }
        Object value = call.getMetadata(LIFECYCLE_CONTEXT_METADATA);
        return value instanceof LifecycleContext context ? context : null;
    }

    private String resolveRuntimeEnvironment(ServiceCall call) {
        String value = runtimeEnvironmentResolver == null ? null : runtimeEnvironmentResolver.get();
        if (isBlank(value)) {
            return "local";
        }
        return value.trim();
    }

    private String resolveUnitEnvironment() {
        String value = unitEnvironmentResolver == null ? null : unitEnvironmentResolver.get();
        if (isBlank(value)) {
            return "local";
        }
        return value.trim();
    }

    private String resolveSecurityCustomerId(ServiceCall call) {
        SecurityContext securityContext = call == null ? null : call.getSecurityContext();
        String customerId = securityContext == null ? null : securityContext.getCustomerId();
        if (!isBlank(customerId)) {
            return customerId.trim();
        }

        if (call != null && call.getParams() != null) {
            JsonElement paramCustomerId = call.getParams().get("customer_id");
            if (paramCustomerId != null && !paramCustomerId.isJsonNull()) {
                String scopedCustomerId = paramCustomerId.getAsString();
                if (!isBlank(scopedCustomerId)) {
                    return scopedCustomerId.trim();
                }
            }
        }

        return null;
    }

    private String resolveProjectId(ServiceCall call) {
        if (call == null) {
            return null;
        }

        String metadataProjectId = firstNonBlank(
                stringValue(call.getMetadata(PROJECT_ID_METADATA)),
                stringValue(call.getMetadata("project_id")));
        String parameterProjectId = stringValue(call.getParams(), "project_id");
        if (!isBlank(metadataProjectId)
                && !isBlank(parameterProjectId)
                && !metadataProjectId.equals(parameterProjectId)) {
            throw new IllegalArgumentException("Conflicting project_id in ServiceCall metadata and parameters");
        }
        return firstNonBlank(metadataProjectId, parameterProjectId);
    }

    public static String runtimeEnvironment() {
        String configured = firstConfigured(
                "EA_PERCH_RUNTIME_ENV",
                "EA_RUNTIME_ENV",
                "EA_ENVIRONMENT",
                "EA-ENVIRONMENT",
                "EA-Environment");
        return isBlank(configured) ? "local" : configured.trim();
    }

    public static String unitEnvironment() {
        String configured = firstConfigured(
                "EA_ENVIRONMENT",
                "EA-ENVIRONMENT",
                "EA-Environment");
        return isBlank(configured) ? "local" : configured.trim();
    }

    private static String firstConfigured(String... keys) {
        for (String key : keys) {
            String property = System.getProperty(key);
            if (!isBlank(property)) {
                return property;
            }
        }
        Environment env = Environment.getInstance();
        for (String key : keys) {
            String value = env.get(key, "");
            if (!isBlank(value)) {
                return value;
            }
        }
        return null;
    }

    private static String idFromObject(JsonObject json, String key) {
        if (json == null || json.has("error")) {
            return null;
        }
        return stringValue(json, key);
    }

    private static String metadataString(ServiceCall call, String key) {
        return call == null ? null : stringValue(call.getMetadata(key));
    }

    private static void addNullable(JsonObject json, String key, String value) {
        if (isBlank(value)) {
            json.add(key, JsonNull.INSTANCE);
        } else {
            json.addProperty(key, value);
        }
    }

    private static void addIfNotBlank(JsonObject json, String key, String value) {
        if (json != null && !isBlank(key) && !isBlank(value)) {
            json.addProperty(key, value.trim());
        }
    }

    private static String firstNonBlank(String first, String second) {
        if (!isBlank(first)) {
            return first;
        }
        return isBlank(second) ? null : second;
    }

    private static String stringValue(JsonObject json, String key) {
        if (json == null || key == null || !json.has(key)) {
            return null;
        }
        JsonElement value = json.get(key);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        try {
            String result = value.getAsString();
            return isBlank(result) ? null : result.trim();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String result = value.toString();
        return isBlank(result) ? null : result.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    enum CallableRole {
        NONE,
        PROCESSOR,
        ACTION,
        SERVICE_CALL
    }

    interface PerchRegistryClient {
        JsonElement execute(ServiceCall parentCall, String methodName, JsonObject params) throws Exception;
    }

    interface RuntimeEnvironmentResolver {
        String get();
    }

    private static final class ServiceCallPerchRegistryClient implements PerchRegistryClient {
        private final Engine engine;
        private final EventManagerServiceIdentity serviceIdentity = new EventManagerServiceIdentity();

        private ServiceCallPerchRegistryClient(Engine engine) {
            this.engine = engine;
        }

        @Override
        public JsonElement execute(ServiceCall parentCall, String methodName, JsonObject params) throws Exception {
            ServiceCall perchCall = serviceIdentity.newServiceCall(engine);
            perchCall.putMetadata(INTERNAL_PERCH_CALL_METADATA, true);
            if (parentCall != null && Boolean.TRUE.equals(parentCall.getMetadata(InternalCallMetadata.INSTALLATION_ADMITTED))
                    && java.util.Set.of("end_task", "end_job", "end_group").contains(methodName)) {
                perchCall.putMetadata(InternalCallMetadata.INSTALLATION_COMPLETION_CALL, true);
            }
            String serviceType = resolvePerchServiceType(methodName);
            if (serviceType != null) {
                perchCall.setType(serviceType);
                perchCall.setParams(params);
                ServiceCallResponse response = engine.execute(perchCall);
                if (response.getHttpStatus() >= 400) {
                    throw new IllegalStateException("Perch service " + serviceType + " failed: "
                            + responseError(response.getBody()));
                }
                return response.getBody();
            }
            return perchCall.execute(PERCH_PLUGIN_ID, methodName, params);
        }

        private String responseError(JsonElement body) {
            if (body != null && body.isJsonObject()) {
                JsonObject object = body.getAsJsonObject();
                String error = stringValue(object, "error");
                if (!isBlank(error)) {
                    return error;
                }
                String message = stringValue(object, "message");
                if (!isBlank(message)) {
                    return message;
                }
            }
            return "HTTP error";
        }

        private String resolvePerchServiceType(String methodName) {
            if (isBlank(methodName)) {
                return null;
            }
            if (methodName.contains(".")) {
                return methodName;
            }
            if (PerchRegistryContract.LIFECYCLE_FUNCTIONS.contains(methodName)) {
                return PerchServiceContract.service(methodName);
            }
            return null;
        }
    }

    private static final class LifecycleContext {
        private final CallableRole role;
        private final String customerId;
        private final String projectId;
        private final String applicationName;
        private final String systemName;
        private final String description;
        private final String unitEnvironment;
        private final String runtimeEnvironment;
        private final String trafficClassification;
        private final String handlerClassName;
        private final String methodName;
        private final String groupName;
        private final String jobName;
        private final String taskName;
        private final JsonObject customJson;

        private boolean startedGroupExecution;
        private boolean startedJobExecution;
        private boolean startedTaskExecution;
        private String groupExecutionId;
        private String jobExecutionId;
        private String taskExecutionId;

        private LifecycleContext(ServiceCall call,
                                 ServiceCallDefinition def,
                                 CallableRole role,
                                 String customerId,
                                 String projectId,
                                 String unitEnvironment,
                                 String runtimeEnvironment) {
            this.role = role;
            this.customerId = customerId;
            this.projectId = projectId;
            this.applicationName = perchApplicationName(def);
            this.systemName = perchSystemName(def);
            this.description = perchDescription(def, call);
            this.unitEnvironment = unitEnvironment;
            this.runtimeEnvironment = runtimeEnvironment;
            this.trafficClassification = trafficClassification(call);
            this.handlerClassName = handlerClassName(def);
            this.methodName = methodName(def);
            this.groupName = "group:" + call.getType();
            this.jobName = jobName(call, role, handlerClassName, methodName);
            this.taskName = "action:" + call.getType();
            this.customJson = customJson(call, def, role);
        }

        private static String jobName(ServiceCall call,
                                      CallableRole role,
                                      String handlerClassName,
                                      String methodName) {
            if (role == CallableRole.ACTION) {
                return "action:" + call.getType();
            }
            if (role == CallableRole.PROCESSOR) {
                return "processor:" + call.getType();
            }
            return handlerClassName + "#" + methodName;
        }

        private static String perchApplicationName(ServiceCallDefinition def) {
            if (def.getAnnotations() != null && def.getAnnotations().perch != null
                    && !isBlank(def.getAnnotations().perch.applicationName)) {
                return def.getAnnotations().perch.applicationName.trim();
            }
            if (isDittoeDefinition(def)) {
                return DITTOE_APPLICATION_NAME;
            }
            return EVENT_ENGINE_APPLICATION_NAME;
        }

        private static String perchSystemName(ServiceCallDefinition def) {
            if (def.getAnnotations() != null && def.getAnnotations().perch != null
                    && !isBlank(def.getAnnotations().perch.systemName)) {
                return def.getAnnotations().perch.systemName.trim();
            }
            return EVERYARROW_SYSTEM_NAME;
        }

        private static boolean isDittoeDefinition(ServiceCallDefinition def) {
            if (def == null) {
                return false;
            }
            String source = def.getSource();
            if (!isBlank(source)
                    && source.toLowerCase(Locale.ROOT).startsWith("plugin:dittoe-swarm-controller")) {
                return true;
            }
            String serviceType = def.getServiceType();
            return !isBlank(serviceType)
                    && (serviceType.startsWith("swarm.") || serviceType.startsWith("dittoe_swarm."));
        }

        private static String perchDescription(ServiceCallDefinition def, ServiceCall call) {
            if (def.getAnnotations() != null && def.getAnnotations().perch != null
                    && !isBlank(def.getAnnotations().perch.description)) {
                return def.getAnnotations().perch.description.trim();
            }
            return "ServiceCall " + call.getType();
        }

        private static JsonObject customJson(ServiceCall call, ServiceCallDefinition def, CallableRole role) {
            JsonObject json = new JsonObject();
            json.addProperty("serviceType", call.getType());
            json.addProperty("role", role.name().toLowerCase(Locale.ROOT));
            json.addProperty("className", handlerClassName(def));
            json.addProperty("methodName", methodName(def));
            json.addProperty("trafficClassification", trafficClassification(call));
            String projectId = firstNonBlank(
                    stringValue(call.getMetadata(PROJECT_ID_METADATA)),
                    stringValue(call.getParams(), "project_id"));
            addIfNotBlank(json, "projectId", projectId);
            JsonObject actor = actorJson(call);
            if (actor.size() > 0) {
                json.add("actor", actor);
            }
            return json;
        }

        private static String handlerClassName(ServiceCallDefinition def) {
            if (def == null) {
                return "unknown";
            }
            String className = firstNonBlank(def.getHandlerClass(), def.getClassName());
            return isBlank(className) ? "unknown" : className;
        }

        private static String methodName(ServiceCallDefinition def) {
            if (def != null && !isBlank(def.getTargetMethodName())) {
                return def.getTargetMethodName().trim();
            }
            return "execute";
        }

        private static JsonObject actorJson(ServiceCall call) {
            JsonObject actor = new JsonObject();
            SecurityContext securityContext = call == null ? null : call.getSecurityContext();
            if (securityContext != null) {
                addIfNotBlank(actor, "principal_id", securityContext.getPrincipalId());
                addIfNotBlank(actor, "administrator_principal_id", securityContext.getAdministratorPrincipalId());
                addIfNotBlank(actor, "impersonation_session_id", securityContext.getImpersonationSessionId());
                addIfNotBlank(actor, "customer_id", securityContext.getCustomerId());
                addIfNotBlank(actor, "auth_provider_id", securityContext.getAuthProviderId());
            }

            JsonObject params = call == null ? null : call.getParams();
            if (!actor.has("principal_id")) {
                addIfNotBlank(actor, "principal_id", stringValue(params, "principal_id"));
            }
            if (!actor.has("auth_provider_id")) {
                addIfNotBlank(actor, "auth_provider_id", stringValue(params, "auth_provider_id"));
            }
            if (actor.size() > 0 && securityContext != null && securityContext.getCredentialType() != null) {
                actor.addProperty("credential_type", securityContext.getCredentialType().name());
            }
            return actor;
        }

        private static void addIfNotBlank(JsonObject json, String key, String value) {
            if (json != null && !isBlank(key) && !isBlank(value)) {
                json.addProperty(key, value.trim());
            }
        }
    }
}
