package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.swarm.domain.RunnerExecutionContext;
import com.everyarrow.eventengine.plugins.swarm.model.PerchHelper;
import com.everyarrow.eventengine.plugins.swarm.model.PerchRuntimeMetadata;
import com.everyarrow.eventengine.spi.annotations.ArtemisQueueSubscription;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.TerminateInstancesRequest;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Listens to the {@code swarm.controller.commands} Artemis queue and dispatches
 * inbound messages through the engine.
 */
public class SwarmCommandProcessor implements ServiceCallHandler {

    private static final Logger log = LoggerFactory.getLogger(SwarmCommandProcessor.class);
    private static final Set<String> RUNNER_PROVIDERS = Set.of("DOCKER", "EC2");
    private static final long CONTINUATION_DELAY_MS = 250L;
    private static final ScheduledExecutorService CONTINUATION_EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "swarm-dag-continuation");
                thread.setDaemon(true);
                return thread;
            });

    private final Engine engine;
    private final PerchHelper perch = new PerchHelper();

    public SwarmCommandProcessor(Engine engine) {
        this.engine = engine;
    }

    @ServiceCallName(value = "swarm.command.dispatch", usagePurpose = com.everyarrow.eventengine.spi.model.UsagePurpose.DELEGATED_EXECUTION)
    @ArtemisQueueSubscription(destination = "swarm.controller.commands", maxRetries = 3)
    public JsonObject dispatch(JsonObject params, String type, String source) throws Exception {
        if (params == null) {
            return error("Null params in swarm command");
        }

        if (params.has("messageType")) {
            JsonObject payload = params.has("payload") && params.get("payload").isJsonObject()
                    ? params.getAsJsonObject("payload")
                    : params;
            return dispatchByMessageType(params.get("messageType").getAsString(), payload);
        }

        String envelopeServiceType = optString(params, "_queueEnvelopeServiceType");
        if (isRunnerStatusEnvelope(envelopeServiceType)) {
            return handleRunnerStatus(params, envelopeServiceType);
        }

        if ("instance.status".equals(envelopeServiceType)) {
            log.info("[swarm] Runner instance status: instance={} legacyType={}",
                    optString(params, "instanceId"), optString(params, "legacyMessageType"));
            JsonObject result = new JsonObject();
            result.addProperty("success", true);
            result.addProperty("status", "instance status received");
            return result;
        }

        if (type != null && isRunnerStatusEnvelope(type)) {
            return handleRunnerStatus(params, type);
        }

        String action = optString(params, "action");
        if (action == null || action.isBlank()) {
            String legacy = optString(params, "legacyMessageType");
            if ("pipeline_completed".equals(legacy)) {
                return handleRunnerStatus(params, legacy);
            }
            return error("Missing 'action' or 'messageType' in swarm command");
        }
        return dispatchByAction(action, params);
    }

    private JsonObject dispatchByMessageType(String messageType, JsonObject payload) throws Exception {
        log.info("[swarm] Received messageType: {}", messageType);
        return switch (messageType) {
            case "start_pipeline_metadata_group" -> {
                JsonObject mapped = payload.deepCopy();
                if (mapped.has("pipelineMetadataGroupId") && !mapped.has("group_id")) {
                    mapped.addProperty("group_id", mapped.get("pipelineMetadataGroupId").getAsString());
                }
                yield dispatchByAction("execute_group", mapped);
            }
            case "schedule_pipeline_metadata_group" ->
                    engineExecute("dittoe_swarm.pipeline.schedule_pipeline_metadata_group", payload);
            case "update_pipeline_metadata_group_schedule" ->
                    engineExecute("dittoe_swarm.pipeline.update_pipeline_metadata_group_schedule", payload);
            case "delete_pipeline_metadata_group_schedule" ->
                    engineExecute("dittoe_swarm.pipeline.delete_pipeline_metadata_group_schedule", payload);
            default -> {
                log.warn("[swarm] Unknown messageType: {}", messageType);
                yield error("Unknown swarm messageType: " + messageType);
            }
        };
    }

    private JsonObject dispatchByAction(String action, JsonObject params) throws Exception {
        log.info("[swarm] Received action: {}", action);
        return switch (action) {
            case "runner_status" -> handleRunnerStatus(params, action);
            case "execute_group" -> handleExecuteGroup(params);
            case "cancel_pipeline" -> handleCancelPipeline(params);
            case "suspend_runner" -> handleSuspendRunner(params);
            default -> {
                log.warn("[swarm] Unknown action: {}", action);
                yield error("Unknown swarm action: " + action);
            }
        };
    }

    private JsonObject handleRunnerStatus(JsonObject params, String messageType) throws Exception {
        String metadataId = optString(params, "pipelineMetadataId");
        if (metadataId == null) {
            metadataId = optString(params, "pipeline_id");
        }

        String status = optString(params, "pipelineStatus");
        if (status == null) {
            status = optString(params, "status");
        }
        boolean heartbeat = "pipeline.heartbeat".equals(messageType)
                || ("runner_status".equals(messageType)
                && status != null
                && "HEARTBEAT".equalsIgnoreCase(status));
        if (heartbeat && (status == null || "HEARTBEAT".equalsIgnoreCase(status))) {
            status = "RUNNING";
        }
        log.info("[swarm] Runner status: pipeline={} status={}", metadataId, heartbeat ? "HEARTBEAT" : status);

        String groupId = optString(params, "pipelineMetadataGroupId");
        if (groupId == null) {
            groupId = optString(params, "group_id");
        }

        String pipelineExecutionId = optString(params, "pipelineExecutionId");
        String groupExecutionId = optString(params, "groupExecutionId");
        String customerId = null;
        String principalId = null;
        String projectId = optString(params, "projectId");
        if (projectId == null) {
            projectId = optString(params, "project_id");
        }

        if (params.has("instrumentation") && params.get("instrumentation").isJsonObject()) {
            JsonObject instr = params.getAsJsonObject("instrumentation");
            customerId = optString(instr, "customerId");
            principalId = instrumentationPrincipalId(instr);
            if (groupExecutionId == null) {
                groupExecutionId = optString(instr, "pipelineGroupExecutionId");
            }
            if (instr.has("pipelines") && instr.get("pipelines").isJsonArray()) {
                for (JsonElement pel : instr.getAsJsonArray("pipelines")) {
                    if (pel.isJsonObject()) {
                        JsonObject pObj = pel.getAsJsonObject();
                        if (metadataId != null && metadataId.equals(optString(pObj, "metadataId"))) {
                            if (pipelineExecutionId == null) {
                                pipelineExecutionId = optString(pObj, "executionId");
                            }
                            break;
                        }
                    }
                }
            }
        }

        if (metadataId == null || groupId == null
                || groupExecutionId == null || pipelineExecutionId == null) {
            throw new IllegalArgumentException(
                    "Runner status requires pipeline, group, group execution, and pipeline execution identity");
        }

        JsonObject dbParams = new JsonObject();
        if (metadataId != null) {
            dbParams.addProperty("pipeline_id", metadataId);
        }
        if (groupId != null) {
            dbParams.addProperty("group_id", groupId);
        }
        if (status != null) {
            dbParams.addProperty("status", status);
        }
        String errorMsg = optString(params, "message");
        if (errorMsg != null) {
            dbParams.addProperty("error", errorMsg);
        }
        String instanceId = optString(params, "instanceId");
        if (isKnownRunnerIdentity(instanceId)) {
            dbParams.addProperty("instance_id", instanceId);
        }
        String instanceProvider = optString(params, "instanceProvider");
        if (instanceProvider != null && !instanceProvider.isBlank()) {
            instanceProvider = instanceProvider.trim().toUpperCase(Locale.ROOT);
            if (!RUNNER_PROVIDERS.contains(instanceProvider)) {
                throw new IllegalArgumentException(
                        "Unsupported DITTOE runner provider '" + instanceProvider + "'; expected DOCKER or EC2");
            }
            dbParams.addProperty("instance_provider", instanceProvider);
        }
        JsonObject executionContext = loadExecutionContext(params, customerId, groupExecutionId);
        String resolvedProvider = optString(executionContext, "provider");
        if (resolvedProvider != null
                && (instanceProvider == null || !resolvedProvider.equalsIgnoreCase(instanceProvider))) {
            throw new IllegalArgumentException(
                    "Runner callback provider does not match the Perch execution context");
        }
        if (pipelineExecutionId != null) {
            dbParams.addProperty("pipeline_execution_id", pipelineExecutionId);
        }
        if (groupExecutionId != null) {
            dbParams.addProperty("group_execution_id", groupExecutionId);
        }

        JsonObject result = engineExecute("dittoe_swarm.pipeline.update_pipeline_status", dbParams);
        boolean stale = result.has("stale") && result.get("stale").getAsBoolean();
        if (result.has("accepted") && !result.get("accepted").getAsBoolean()) {
            stale = true;
        }
        if (stale) {
            log.warn("[swarm] Ignoring stale runner callback for pipeline {} execution {}; current group execution is {}",
                    metadataId,
                    groupExecutionId,
                    optString(result, "group_execution_id"));
            return result;
        }
        closePerchPipelineExecution(params, status, errorMsg);
        deleteRunnerCredentials(params, status);

        // Kahn's algorithm: if a pipeline finished, trigger launch of next ready pipelines
        if (groupId != null && isFinalPipelineStatus(status)) {
            JsonObject provisionParams = new JsonObject();
            provisionParams.addProperty("group_id", groupId);
            if (projectId != null) {
                provisionParams.addProperty("project_id", projectId);
            }
            if (customerId != null) {
                provisionParams.addProperty("customer_id", customerId);
            }
            if (principalId != null) {
                provisionParams.addProperty("principal_id", principalId);
                provisionParams.addProperty("userId", principalId);
            }
            if (groupExecutionId != null) {
                provisionParams.addProperty("group_execution_id", groupExecutionId);
            }
            if (instanceProvider != null) {
                provisionParams.addProperty("runner_provider", instanceProvider);
            }
            if (executionContext.size() > 0) {
                provisionParams.add("execution_context", executionContext);
            }
            provisionParams.addProperty("continuation", true);
            scheduleProvisioningContinuation(provisionParams, groupExecutionId);
        }

        return result;
    }

    private JsonObject loadExecutionContext(
            JsonObject params,
            String customerId,
            String groupExecutionId) throws Exception {
        if (customerId == null || groupExecutionId == null) {
            return new JsonObject();
        }
        return perch.executionContextForExecution(
                internalCall("swarm.command.dispatch", params), customerId, groupExecutionId);
    }

    private void scheduleProvisioningContinuation(JsonObject provisionParams, String groupExecutionId) {
        JsonObject deferredParams = provisionParams.deepCopy();
        CONTINUATION_EXECUTOR.schedule(() -> {
            try {
                executeProvisioning(deferredParams, groupExecutionId);
            } catch (Exception e) {
                log.error("[swarm] Failed to execute deferred provisioning for group completion update", e);
            }
        }, CONTINUATION_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private boolean isKnownRunnerIdentity(String instanceId) {
        return instanceId != null
                && !instanceId.isBlank()
                && !"unknown".equalsIgnoreCase(instanceId);
    }

    private boolean isRunnerStatusEnvelope(String serviceType) {
        return "pipeline.status".equals(serviceType) || "pipeline.heartbeat".equals(serviceType);
    }

    private void closePerchPipelineExecution(JsonObject params, String status, String message) {
        if (!isFinalPipelineStatus(status) || !params.has("instrumentation") || !params.get("instrumentation").isJsonObject()) {
            return;
        }

        JsonObject instrumentation = params.getAsJsonObject("instrumentation");
        JsonArray pipelines = instrumentation.has("pipelines") && instrumentation.get("pipelines").isJsonArray()
                ? instrumentation.getAsJsonArray("pipelines")
                : new JsonArray();
        Exception failure = failureForStatus(status, message);
        ServiceCall call = internalCall("swarm.command.dispatch", params);

        for (JsonElement element : pipelines) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject pipeline = element.getAsJsonObject();
            String executionId = optString(pipeline, "executionId");
            if (executionId == null) {
                continue;
            }
            try {
                perch.endJob(call, executionId, failure);
                log.info("[swarm] Closed Perch job execution {} for status={}", executionId, status);
            } catch (Exception e) {
                if (e.getMessage() != null && e.getMessage().toLowerCase().contains("already ended")) {
                    log.info("[swarm] Perch job execution {} already closed", executionId);
                } else {
                    log.warn("[swarm] Could not close Perch job execution {}: {}", executionId, e.getMessage());
                }
            }
        }

        String groupExecutionId = optString(instrumentation, "pipelineGroupExecutionId");
        if (groupExecutionId != null) {
            try {
                String groupId = optString(params, "pipelineMetadataGroupId");
                if (groupId == null) groupId = optString(params, "group_id");

                boolean groupFinished = false;
                if (groupId != null) {
                    JsonObject groupStatusParams = new JsonObject();
                    groupStatusParams.addProperty("group_id", groupId);
                    JsonObject statusResult = engineExecute("dittoe_swarm.pipeline.get_pipeline_group_status", groupStatusParams);
                    String groupStatus = null;
                    if (statusResult.has("status") && !statusResult.get("status").isJsonNull()) {
                        groupStatus = statusResult.get("status").getAsString();
                    } else if (statusResult.has("data") && statusResult.get("data").isJsonObject()) {
                        JsonObject dataObj = statusResult.getAsJsonObject("data");
                        if (dataObj.has("status") && !dataObj.get("status").isJsonNull()) {
                            groupStatus = dataObj.get("status").getAsString();
                        }
                    }
                    groupFinished = isFinalGroupStatus(groupStatus);
                }

                if (groupFinished) {
                    perch.endGroup(call, groupExecutionId, failure);
                    log.info("[swarm] Closed Perch group execution {} for status={}", groupExecutionId, status);
                } else {
                    log.info("[swarm] Perch group execution {} not closed yet, other pipelines in progress", groupExecutionId);
                }
            } catch (Exception e) {
                if (e.getMessage() != null && e.getMessage().toLowerCase().contains("already ended")) {
                    log.info("[swarm] Perch group execution {} already closed", groupExecutionId);
                } else {
                    log.warn("[swarm] Could not close Perch group execution {}: {}", groupExecutionId, e.getMessage());
                }
            }
        }
    }

    private void deleteRunnerCredentials(JsonObject params, String status) {
        if (!isFinalPipelineStatus(status) || !params.has("instrumentation") || !params.get("instrumentation").isJsonObject()) {
            return;
        }

        JsonObject instrumentation = params.getAsJsonObject("instrumentation");
        deleteRunnerCredential(optString(instrumentation, "runnerDatamoverCredentialId"));
        deleteRunnerCredential(optString(instrumentation, "runnerPerchCredentialId"));
    }

    private void deleteRunnerCredential(String credentialId) {
        if (credentialId == null) {
            return;
        }
        try {
            JsonObject params = new JsonObject();
            params.addProperty("id", credentialId);
            engineExecute("security.access_control.api_key_delete", params);
            log.info("[swarm] Deleted runner credential {}", credentialId);
        } catch (Exception e) {
            log.warn("[swarm] Could not delete runner credential {}: {}", credentialId, e.getMessage());
        }
    }

    private boolean isFinalPipelineStatus(String status) {
        return "SUCCESSFUL".equals(status)
                || "COMPLETED_WITH_ERRORS".equals(status)
                || "FAILED".equals(status)
                || "TIMED_OUT".equals(status)
                || "CANCELLED".equals(status);
    }

    private boolean isFinalGroupStatus(String status) {
        return "SUCCESSFUL".equals(status)
                || "COMPLETED_WITH_ERRORS".equals(status)
                || "FAILED".equals(status)
                || "TIMED_OUT".equals(status)
                || "CANCELLED".equals(status);
    }

    private Exception failureForStatus(String status, String message) {
        if ("SUCCESSFUL".equals(status)) {
            return null;
        }
        String detail = message != null ? message : status;
        return new Exception(detail);
    }

    private JsonObject handleExecuteGroup(JsonObject params) throws Exception {
        String groupId = optString(params, "group_id");
        String projectId = optString(params, "project_id");
        String customerId = optString(params, "customer_id");
        log.info("[swarm] Execute group request: {}", groupId);

        if (groupId == null || groupId.isBlank()) {
            return error("group_id is required");
        }
        if (projectId == null || projectId.isBlank()) {
            return error("project_id is required");
        }

        RunnerExecutionContext executionContext =
                RunnerExecutionContext.resolve(params, Environment.getInstance());
        JsonObject executionParams = params.deepCopy();
        executionContext.applyTo(executionParams);
        String principalId = requestPrincipalId(params);
        if (principalId != null) {
            executionParams.getAsJsonObject("execution_context")
                    .addProperty("initiating_principal_id", principalId);
        }

        if (customerId == null) {
            customerId = resolveGroupCustomerId(groupId, projectId);
        }

        JsonObject groupParams = new JsonObject();
        groupParams.addProperty("id", groupId);
        groupParams.addProperty("project_id", projectId);
        if (customerId != null) {
            groupParams.addProperty("customer_id", customerId);
        }
        groupParams.addProperty("include_pipeline_metadata", "full");
        JsonObject groupResult = engineExecute(
                "dittoe_swarm.pipeline.get_pipeline_metadata_group", groupParams);

        JsonElement pipelineList = groupResult.get("pipelineMetadataList");
        if (pipelineList == null || !pipelineList.isJsonArray()
                || pipelineList.getAsJsonArray().isEmpty()) {
            log.warn("[swarm] Group {} service response had no pipelineMetadataList; loading mapped pipelines from DB fallback", groupId);
            pipelineList = fetchGroupPipelinesFromDb(groupId, projectId, customerId);
        }
        if (pipelineList == null || !pipelineList.isJsonArray()
                || pipelineList.getAsJsonArray().isEmpty()) {
            log.warn("[swarm] No pipelines found for group {}", groupId);
            return error("No pipelines found for group " + groupId);
        }

        String resolvedCustomerId = customerId != null ? customerId : optString(groupResult, "customer_id");
        if (resolvedCustomerId == null) {
            resolvedCustomerId = resolveGroupCustomerId(groupId, projectId);
        }
        JsonObject validationParams = new JsonObject();
        validationParams.add("pipelineMetadataList", pipelineList.deepCopy());
        JsonObject validation = engineExecute("dittoe.run.prepare_saved", validationParams);
        if (!validation.has("success") || !validation.get("success").isJsonPrimitive()
                || !validation.getAsJsonPrimitive("success").isBoolean()
                || !validation.get("success").getAsBoolean()) {
            String validationError = optString(validation, "error");
            return error(validationError != null ? validationError
                    : "Cannot start orchestration: connection validation did not complete successfully.");
        }
        String perchGroupId = resolvePerchGroupId(executionParams, groupResult, resolvedCustomerId);
        String groupExecutionId = startPerchGroupExecution(
                executionParams, groupId, resolvedCustomerId, perchGroupId);

        JsonObject provisionParams = new JsonObject();
        provisionParams.addProperty("group_id", groupId);
        provisionParams.addProperty("project_id", projectId);
        provisionParams.add("dag", pipelineList);
        if (resolvedCustomerId != null) {
            provisionParams.addProperty("customer_id", resolvedCustomerId);
        }
        if (principalId != null) {
            provisionParams.addProperty("principal_id", principalId);
            provisionParams.addProperty("userId", principalId);
        }
        if (groupExecutionId != null) {
            provisionParams.addProperty("group_execution_id", groupExecutionId);
        }
        provisionParams.addProperty("runner_provider", executionContext.provider().name());
        provisionParams.add(
                "execution_context",
                executionParams.getAsJsonObject("execution_context").deepCopy());

        return executeProvisioning(provisionParams, groupExecutionId);
    }

    private JsonArray fetchGroupPipelinesFromDb(String groupId, String projectId, String customerId) {
        JsonArray pipelines = new JsonArray();
        if (groupId == null || groupId.isBlank() || projectId == null || projectId.isBlank()
                || customerId == null || customerId.isBlank()) {
            return pipelines;
        }

        try (java.sql.Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                     SELECT pm.id::text,
                            COALESCE(pm.name, pm.id::text) AS name,
                            pms.status
                     FROM pipeline.pipeline_metadata_group_mapping m
                     JOIN pipeline.pipeline_metadata pm ON pm.id = m.id
                 LEFT JOIN pipeline.pipeline_metadata_status pms
                        ON pms.group_id = m.group_id
                       AND pms.pmd_id = m.id
                 WHERE m.group_id = ?::uuid
                   AND m.project_id = ?::uuid
                   AND pm.project_id = ?::uuid
                   AND pm.customer_id = ?::uuid
                   AND COALESCE(m.is_deleted, false) = false
                 ORDER BY pm.name NULLS LAST, pm.id
                 """)) {
            statement.setString(1, groupId);
            statement.setString(2, projectId);
            statement.setString(3, projectId);
            statement.setString(4, customerId);
            try (java.sql.ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    JsonObject pipeline = new JsonObject();
                    pipeline.addProperty("id", resultSet.getString("id"));
                    pipeline.addProperty("name", resultSet.getString("name"));
                    pipeline.addProperty("shortName", resultSet.getString("name"));
                    String status = resultSet.getString("status");
                    if (status != null && !status.isBlank()) {
                        pipeline.addProperty("status", status);
                    }
                    pipelines.add(pipeline);
                }
            }
            log.warn("[swarm] Loaded {} pipeline(s) for group {} from DB fallback", pipelines.size(), groupId);
        } catch (Exception e) {
            log.warn("[swarm] Could not load pipelines for group {} from DB fallback: {}", groupId, e.getMessage());
        }

        return pipelines;
    }

    private String resolveGroupCustomerId(String groupId, String projectId) {
        if (groupId == null || groupId.isBlank() || projectId == null || projectId.isBlank()) {
            return null;
        }

        try (java.sql.Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                     SELECT customer_id::text
                     FROM pipeline.pipeline_metadata_group
                     WHERE id = ?::uuid
                       AND project_id = ?::uuid
                     """)) {
            statement.setString(1, groupId);
            statement.setString(2, projectId);
            try (java.sql.ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    String customerId = resultSet.getString(1);
                    if (customerId != null && !customerId.isBlank()) {
                        log.info("[swarm] Resolved customer_id={} from pipeline_metadata_group {}", customerId, groupId);
                        return customerId;
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[swarm] Could not resolve customer_id for group {}: {}", groupId, e.getMessage());
        }

        return null;
    }

    private String resolvePerchGroupId(JsonObject params, JsonObject groupResult, String customerId) {
        String perchGroupId = optString(groupResult, "instrument_unit_group_id");
        if (perchGroupId != null) {
            return perchGroupId;
        }

        String groupId = optString(params, "group_id");
        if (groupId != null) {
            try {
                JsonObject lookupParams = new JsonObject();
                lookupParams.addProperty("id", groupId);
                lookupParams.addProperty("project_id", optString(params, "project_id"));
                if (customerId != null) {
                    lookupParams.addProperty("customer_id", customerId);
                }
                JsonObject lookupResult = engineExecute(
                        "dittoe_swarm.pipeline.get_pipeline_metadata_group_instrument_unit_id", lookupParams);
                String resolved = optString(lookupResult, "instrument_unit_id");
                if (resolved != null) {
                    try {
                        JsonObject perchGroup = perch.getGroup(internalCall("swarm.command.dispatch", params), customerId, resolved);
                        if (optString(perchGroup, "group_id") != null) {
                            log.info("[swarm] Resolved Perch group from TAP metadata: groupId='{}' id='{}'", groupId, resolved);
                            return resolved;
                        }
                        log.warn("[swarm] TAP instrumentation group id '{}' is not present in Perch", resolved);
                    } catch (Exception e) {
                        log.warn("[swarm] TAP instrumentation group id '{}' is not present in Perch: {}", resolved, e.getMessage());
                    }
                }
            } catch (Exception e) {
                log.warn("[swarm] TAP instrumentation group lookup failed: {}", e.getMessage());
            }
        }

        if (customerId == null) {
            return null;
        }

        String groupName = optString(groupResult, "name");
        if (groupName == null) {
            return null;
        }

        try {
            JsonObject perchGroup = perch.getGroupByName(internalCall("swarm.command.dispatch", params), customerId, groupName);
            String resolved = optString(perchGroup, "group_id");
            if (resolved != null) {
                log.info("[swarm] Resolved Perch group by name fallback: name='{}' id='{}'", groupName, resolved);
                return resolved;
            }
        } catch (Exception e) {
            log.warn("[swarm] Name-based Perch group lookup failed: {}", e.getMessage());
        }

        try {
            String created = perch.resolveOrCreateGroup(
                    internalCall("swarm.command.dispatch", params),
                    customerId,
                    groupName,
                    new PerchHelper.UnitMetadata(
                            PerchHelper.APPLICATION_DITTOE,
                            PerchHelper.SYSTEM_EVERYARROW,
                            "Pipeline metadata group execution"));
            log.info("[swarm] Created Perch group by name fallback: name='{}' id='{}'", groupName, created);
            return created;
        } catch (Exception e) {
            log.warn("[swarm] Could not create Perch group for TAP group '{}': {}", groupName, e.getMessage());
            return null;
        }
    }

    private String startPerchGroupExecution(
            JsonObject params,
            String tapGroupId,
            String customerId,
            String perchGroupId) throws Exception {
        log.info("[swarm] Perch group start: perchGroupId='{}' customerId='{}'", perchGroupId, customerId);
        if (perchGroupId == null || customerId == null) {
            throw new IllegalStateException(
                    "Cannot start DITTOE group " + tapGroupId + " without its Perch group and customer scope");
        }

        String groupExecutionId = perch.startGroup(
                internalCall("swarm.command.dispatch", params), customerId, perchGroupId);
        log.info("[swarm] Started Perch group execution: {}", groupExecutionId);
        return groupExecutionId;
    }

    private JsonObject executeProvisioning(JsonObject provisionParams, String groupExecutionId) throws Exception {
        ServiceCall call = internalCall("swarm.provision.launch_group", provisionParams);
        if (groupExecutionId != null) {
            call.putMetadata(PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID, groupExecutionId);
        }
        ServiceCallResponse response = engine.execute(call);
        JsonObject result = response.getBody() != null && response.getBody().isJsonObject()
                ? response.getBody().getAsJsonObject()
                : new JsonObject();
        if (groupExecutionId != null && isFailure(result)) {
            closeProvisioningGroupExecution(call, groupExecutionId, optString(result, "error"));
        }
        return result;
    }

    private boolean isFailure(JsonObject result) {
        if (result == null || !result.has("success") || result.get("success").isJsonNull()) {
            return false;
        }
        return !result.get("success").getAsBoolean();
    }

    private void closeProvisioningGroupExecution(ServiceCall call, String groupExecutionId, String message) {
        try {
            perch.endGroup(call, groupExecutionId, failureForStatus("FAILED", message));
            log.info("[swarm] Closed Perch group execution {} after provisioning failure", groupExecutionId);
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().toLowerCase().contains("already ended")) {
                log.info("[swarm] Perch group execution {} already closed after provisioning failure", groupExecutionId);
            } else {
                log.warn("[swarm] Could not close Perch group execution {} after provisioning failure: {}",
                        groupExecutionId, e.getMessage());
            }
        }
    }

    private JsonObject handleCancelPipeline(JsonObject params) throws Exception {
        String pipelineId = optString(params, "pipeline_id");
        log.info("[swarm] Cancel pipeline: {}", pipelineId);
        return engineExecute("dittoe_swarm.pipeline.update_pipeline_status", params);
    }

    private JsonObject handleSuspendRunner(JsonObject params) {
        String instanceId = optString(params, "instanceId");
        if (instanceId == null) {
            instanceId = optString(params, "runner_id");
        }
        log.info("[swarm] Suspend/terminate runner: {}", instanceId);

        if (instanceId == null) {
            return error("suspend_runner requires instanceId or runner_id");
        }

        try {
            Ec2Client.create().terminateInstances(
                    TerminateInstancesRequest.builder().instanceIds(instanceId).build());
            log.info("[swarm] Terminated EC2 instance {}", instanceId);
            JsonObject result = new JsonObject();
            result.addProperty("success", true);
            result.addProperty("instanceId", instanceId);
            return result;
        } catch (Exception e) {
            log.error("[swarm] Failed to terminate EC2 instance {}", instanceId, e);
            return error("Failed to terminate instance " + instanceId + ": " + e.getMessage());
        }
    }

    private JsonObject engineExecute(String serviceType, JsonObject params) throws Exception {
        ServiceCallResponse response = engine.execute(internalCall(serviceType, params));
        return response.getBody() != null && response.getBody().isJsonObject()
                ? response.getBody().getAsJsonObject()
                : new JsonObject();
    }

    private ServiceCall internalCall(String serviceType, JsonObject params) {
        ServiceCall call = new ServiceCall(engine);
        call.setType(serviceType);
        call.setParams(params == null ? new JsonObject() : params);
        call.setSource(ServiceCallSource.INTERNAL);
        call.putMetadata(InternalCallMetadata.PERCH_LIFECYCLE_CALL, true);
        call.putMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        return call;
    }

    @Override
    public JsonObject execute(JsonObject params, String type, String source) throws Exception {
        return dispatch(params, type, source);
    }

    private static String optString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        return obj.get(key).getAsString();
    }

    private String instrumentationPrincipalId(JsonObject instrumentation) {
        String principalId = optString(instrumentation, "principalId");
        if (principalId != null) {
            return principalId;
        }
        principalId = optString(instrumentation, "userId");
        if (principalId != null) {
            log.warn("[swarm] Using deprecated instrumentation.userId as principal_id fallback; runner should send instrumentation.principalId");
        }
        return principalId;
    }

    private String requestPrincipalId(JsonObject params) {
        String principalId = optString(params, "principal_id");
        if (principalId != null) {
            return principalId;
        }
        if (params != null && params.has("_security") && params.get("_security").isJsonObject()) {
            principalId = optString(params.getAsJsonObject("_security"), "principal_id");
            if (principalId != null) {
                return principalId;
            }
        }

        principalId = firstNonBlank(
                optString(params, "userId"),
                optString(params, "user_id"),
                params != null && params.has("_security") && params.get("_security").isJsonObject()
                        ? optString(params.getAsJsonObject("_security"), "user_id")
                        : null);
        if (principalId != null) {
            log.warn("[swarm] Using deprecated userId/user_id as principal_id fallback; caller should send principal_id");
            return principalId;
        }
        principalId = Environment.getInstance().get("EA_EVENT_MANAGER_SERVICE_PRINCIPAL_ID", "");
        if (principalId != null && !principalId.isBlank()) {
            log.warn("[swarm] Using EA_EVENT_MANAGER_SERVICE_PRINCIPAL_ID as principal_id fallback for internal swarm start");
            return principalId.trim();
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private static JsonObject error(String message) {
        JsonObject err = new JsonObject();
        err.addProperty("success", false);
        err.addProperty("error", message);
        return err;
    }
}
