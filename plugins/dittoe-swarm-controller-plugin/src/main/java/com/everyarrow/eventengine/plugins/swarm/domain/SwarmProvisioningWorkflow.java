package com.everyarrow.eventengine.plugins.swarm.domain;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.swarm.model.PerchHelper;
import com.everyarrow.eventengine.plugins.swarm.model.PerchHelper.UnitMetadata;
import com.everyarrow.eventengine.plugins.swarm.model.PerchRuntimeMetadata;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.security.CryptoUtils;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.queues.QueueProducer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Coordinates provider-neutral pipeline preparation and delegates runner capacity acquisition.
 *
 * <p>Invoked internally when {@code SwarmCommandHandler.handleExecuteGroup()}
 * dispatches to {@code swarm.provision.launch_group}.  For each PENDING
 * pipeline in the DAG this handler:
 * <ol>
 *   <li>Creates the EFS directory structure for the pipeline run</li>
 *   <li>Downloads Pipeline Metadata (PMD) via the engine and saves it to EFS</li>
 *   <li>Dispatches to existing Docker capacity or provisions an EC2 runner</li>
 *   <li>Persists a QUEUED row fenced by the Perch pipeline execution attempt</li>
 *   <li>Sends a {@code pipeline.execute} message to the runner queue</li>
 * </ol>
 *
 * <h2>Environment variables (via {@code Environment})</h2>
 * <ul>
 *   <li>{@code SWARM_RUNNER_PROVIDER}      - required: {@code DOCKER} or {@code EC2}</li>
 *   <li>{@code SWARM_DOCKER_RUNNER_ID}     - required when provider is {@code DOCKER}</li>
 *   <li>{@code SWARM_EC2_AMI_ID}          - runner AMI ID</li>
 *   <li>{@code SWARM_EC2_INSTANCE_TYPE}    - default {@code t3.small}</li>
 *   <li>{@code SWARM_EC2_SECURITY_GROUP}   - security group for runners</li>
 *   <li>{@code SWARM_EC2_IAM_ROLE}         â€“ IAM instance profile name</li>
 *   <li>{@code SWARM_EC2_KEY_NAME}         â€“ SSH key pair (optional)</li>
 *   <li>{@code SWARM_EC2_SUBNET_ID}        â€“ subnet for runner placement</li>
 *   <li>{@code SWARM_EC2_VOLUME_SIZE}      â€“ root volume GB (default 8)</li>
 *   <li>{@code SWARM_AMQ_HOST}             â€“ engine private IP for Artemis</li>
 *   <li>{@code SWARM_RUNNER_QUEUE}         â€“ queue runners listen on</li>
 *   <li>{@code EFS_MOUNT_PATH}             â€“ local EFS mount point</li>
 *   <li>{@code EFS_FILE_SYSTEM_ID}         â€“ EFS filesystem ID</li>
 *   <li>{@code EFS_ACCESS_POINT_ID}        â€“ EFS access point ID</li>
 * </ul>
 */
public class SwarmProvisioningWorkflow {

    private static final Logger log = LoggerFactory.getLogger(SwarmProvisioningWorkflow.class);
    private static final String API_KEY_CREATE_SERVICE = "security.access_control.api_key_create";
    private static final String DEFAULT_INSTRUMENTATION_URI = "https://dev.backend.everyarrow.io/ea-console";
    private static final Map<String, ReentrantLock> GROUP_LOCKS = new ConcurrentHashMap<>();
    private static final Map<String, ScheduledFuture<?>> CAPACITY_RETRIES = new ConcurrentHashMap<>();
    private static final ScheduledExecutorService CAPACITY_RETRY_EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "swarm-capacity-retry");
                thread.setDaemon(true);
                return thread;
            });

    private final Engine engine;
    private final Map<RunnerExecutionContext.Provider, RunnerCapacityAdapter> capacityAdapters;
    private volatile Ec2Client ec2Client;
    private volatile String userdataTemplate;

    private record RunnerCredential(String id, String key) {
        boolean hasKey() {
            return key != null && !key.isBlank();
        }
    }

    public SwarmProvisioningWorkflow(Engine engine) {
        this.engine = engine;
        this.capacityAdapters = Map.of(
                RunnerExecutionContext.Provider.DOCKER,
                new DockerRunnerCapacityAdapter(() -> countActiveDockerPipelines(
                        Environment.getInstance().get("SWARM_DOCKER_RUNNER_ID"))),
                RunnerExecutionContext.Provider.EC2,
                new Ec2RunnerCapacityAdapter(this::countActiveEc2Runners, this::launchEc2Instance));
    }

    SwarmProvisioningWorkflow(
            Engine engine,
            Map<RunnerExecutionContext.Provider, RunnerCapacityAdapter> capacityAdapters) {
        this.engine = engine;
        this.capacityAdapters = Map.copyOf(capacityAdapters);
    }

    private RunnerCapacityAdapter requireCapacityAdapter(RunnerExecutionContext.Provider provider) {
        RunnerCapacityAdapter adapter = capacityAdapters.get(provider);
        if (adapter == null) {
            throw new IllegalArgumentException("Unsupported DITTOE runner capacity provider: " + provider);
        }
        return adapter;
    }

    public JsonObject launchGroup(ServiceCall call) throws Exception {
        JsonObject params = call == null || call.getParams() == null ? new JsonObject() : call.getParams();
        String groupId = optString(params, "group_id");
        if (groupId == null) {
            return error("Missing group_id");
        }

        ReentrantLock lock = GROUP_LOCKS.computeIfAbsent(groupId, ignored -> new ReentrantLock());
        lock.lock();
        try {
            return launchGroupInternal(call, params);
        } finally {
            lock.unlock();
        }
    }

    private JsonObject launchGroupInternal(ServiceCall call, JsonObject params) throws Exception {
        String groupId = optString(params, "group_id");
        if (groupId == null) {
            return error("Missing group_id");
        }
        String projectId = optString(params, "project_id");
        if (projectId == null) {
            return error("Missing project_id");
        }

        Environment env = Environment.getInstance();
        RunnerExecutionContext executionContext = RunnerExecutionContext.resolve(params, env);
        RunnerCapacityAdapter capacityAdapter = requireCapacityAdapter(executionContext.provider());

        log.info("[swarm-provision] Launching group: {}", groupId);

        String customerId = optString(params, "customer_id");
        if (customerId == null) {
            customerId = resolveGroupCustomerId(groupId, projectId);
        }
        String principalId = requestPrincipalId(call, params);

        String efsMountPath = env.get("EFS_MOUNT_PATH");
        String runnerQueue = env.get("SWARM_RUNNER_QUEUE", "swarm.runner.commands");
        String perchGroupExecutionId = metadataValue(call, PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID);
        if (perchGroupExecutionId == null) {
            perchGroupExecutionId = optString(params, "group_execution_id");
        }
        String groupRunId = perchGroupExecutionId != null ? perchGroupExecutionId : UUID.randomUUID().toString();
        String perchGroupId = resolvePerchGroupUnitId(call, customerId, perchGroupExecutionId);

        if (shouldInitializeExecution(params)) {
            ensurePendingStatuses(groupId, principalId);
            resetRestartableStatuses(groupId, groupRunId);
        } else {
            log.info("[swarm-provision] Continuing execution {} for group {}", groupRunId, groupId);
        }

        // Call fetch_and_lock_ready_pipelines to find newly ready pipelines
        JsonObject readyParams = new JsonObject();
        readyParams.addProperty("group_id", groupId);
        readyParams.addProperty("project_id", projectId);
        if (customerId != null) {
            readyParams.addProperty("customer_id", customerId);
        }
        readyParams.addProperty("group_execution_id", groupRunId);
        if (principalId != null) {
            readyParams.addProperty("started_by_principal_id", principalId);
            readyParams.addProperty("started_by_id", principalId);
        }
        JsonObject readyResult = engineExecute("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines", readyParams);

        JsonArray pipelines = null;
        if (readyResult.has("pipelines") && readyResult.get("pipelines").isJsonArray()) {
            pipelines = readyResult.getAsJsonArray("pipelines");
        } else if (readyResult.has("data") && readyResult.get("data").isJsonObject()) {
            JsonObject data = readyResult.getAsJsonObject("data");
            if (data.has("pipelines") && data.get("pipelines").isJsonArray()) {
                pipelines = data.getAsJsonArray("pipelines");
            }
        } else if (readyResult.has("data") && readyResult.get("data").isJsonArray()) {
            pipelines = readyResult.getAsJsonArray("data");
        }

        if (pipelines == null || pipelines.isEmpty()) {
            log.info("[swarm-provision] No ready pipelines to launch for group {}", groupId);
            return ok("No pipelines to launch for group " + groupId);
        }

        if (principalId == null) {
            markReadyPipelinesFailed(groupId, pipelines, "Missing principal_id for runner credential creation");
            return error("Missing principal_id for runner credential creation");
        }
        RunnerCredential datamoverCredential = createRunnerCredential(
                principalId,
                customerId,
                env.get("CONSOLE_ID"),
                runnerCredentialName("dm", groupRunId));
        RunnerCredential perchCredential = createRunnerCredential(
                principalId,
                customerId,
                env.get("PERCH_CONSOLE_ID"),
                runnerCredentialName("perch", groupRunId));
        if (datamoverCredential == null || !datamoverCredential.hasKey()
                || perchCredential == null || !perchCredential.hasKey()) {
            log.error("[swarm-provision] Missing required runner credential(s) for principalId={} datamover={} perch={}; aborting before runner launch",
                    principalId,
                    datamoverCredential != null && datamoverCredential.hasKey() ? "OK" : "MISSING",
                    perchCredential != null && perchCredential.hasKey() ? "OK" : "MISSING");
            markReadyPipelinesFailed(groupId, pipelines, "Missing required runner credential(s) for runner launch");
            return error("Missing required runner credential(s) for runner launch");
        }

        int maxConcurrentRunners = Integer.parseInt(env.get("SWARM_MAX_CONCURRENT_RUNNERS", "3"));
        int activeRunners = capacityAdapter.activeCount();
        int availableSlots = Math.max(0, maxConcurrentRunners - activeRunners);
        if (availableSlots == 0) {
            resetReadyPipelinesToPending(groupId, groupRunId, pipelines);
            log.info("[swarm-provision] Runner capacity full ({}/{}); deferred {} pipelines",
                    activeRunners, maxConcurrentRunners, pipelines.size());
            return ok("Runner capacity full; pipelines deferred");
        }

        int launched = 0;
        int failed = 0;
        List<String> instanceIds = new ArrayList<>();

        for (int pipelineIndex = 0; pipelineIndex < pipelines.size(); pipelineIndex++) {
            JsonElement el = pipelines.get(pipelineIndex);
            if (!el.isJsonObject()) continue;
            JsonObject node = normalizeReadyPipelineNode(el.getAsJsonObject());

            // DAG node structure can be:
            //   - { id, data: { label, metadata_id, status, ... }, dependencies }  (execution DAG)
            //   - { id, shortName, name, ... }  (pipeline metadata list from get_pipeline_metadata_group)
            //   - { pmd_id, pipeline_metadata }                                    (fetch_and_lock_ready_pipelines)
            JsonObject data = node.has("data") && node.get("data").isJsonObject()
                    ? node.getAsJsonObject("data") : node;

            String metadataId = optString(data, "metadata_id");
            if (metadataId == null) metadataId = optString(node, "id");
            if (metadataId == null) continue;

            String status = optString(data, "status");
            if (status != null && !"PENDING".equals(status) && !"WAITING".equals(status)) {
                log.debug("[swarm-provision] Skipping pipeline {} status={}", metadataId, status);
                continue;
            }

            if (launched >= availableSlots) {
                resetPipelineToPending(groupId, groupRunId, metadataId);
                continue;
            }

            // label (execution DAG) â†’ shortName â†’ name â†’ null
            String pipelineName = optString(data, "label");
            if (pipelineName == null) pipelineName = optString(node, "shortName");
            if (pipelineName == null) pipelineName = optString(node, "name");
            String groupExecutionId = groupRunId;
            String startTime = String.valueOf(Instant.now().toEpochMilli());

            // Extract Perch job ID from the instrumentation behavior
            String perchJobId = null;
            if (node.has("behaviors") && node.get("behaviors").isJsonArray()) {
                for (JsonElement bel : node.getAsJsonArray("behaviors")) {
                    if (!bel.isJsonObject()) continue;
                    JsonObject beh = bel.getAsJsonObject();
                    if ("Instrumentation".equals(optString(beh, "behaviorType"))
                            && beh.has("properties") && beh.get("properties").isJsonObject()) {
                        perchJobId = optString(beh.getAsJsonObject("properties"), "jobId");
                        break;
                    }
                }
            }

            log.info("[swarm-provision] Processing pipeline {} ({})", metadataId, pipelineName);

            JsonObject pipelinePerch = null;
            String pipelineExecutionId = null;
            try {
                // 1. EFS directory + PMD download
                String baseDir = null;
                if (efsMountPath != null) {
                    baseDir = prepareEfs(efsMountPath, customerId, projectId, groupId,
                            groupExecutionId, startTime, metadataId);
                }

                // 2. Dispatch to the Docker pool or launch an EC2 runner.
                RunnerCapacityAdapter.Capacity capacity = capacityAdapter.acquire(
                        new RunnerCapacityAdapter.Request(
                                executionContext.runtimeReference(), metadataId, pipelineName));
                String instanceId = capacity.instanceId();
                if (instanceId != null) {
                    instanceIds.add(instanceId);
                }

                // 3. Set up full Perch instrumentation for this pipeline
                pipelinePerch = buildPipelinePerchInstr(call,
                        pipelineName, perchJobId, perchGroupId, perchGroupExecutionId, customerId,
                        Path.of(efsMountPath).toAbsolutePath().normalize().relativize(
                                Path.of(baseDir, pipelineRuntimeKey(metadataId), startTime).toAbsolutePath().normalize())
                                .toString().replace('\\', '/'));

                // 4. Persist the immutable execution attempt before publishing its command.
                // pipeline_execution_id is the attempt fence shared by the controller and runner.
                pipelineExecutionId = pipelinePerch == null
                        ? null : optString(pipelinePerch, "jobExecutionId");
                if (isBlank(pipelineExecutionId)) {
                    throw new IllegalStateException("Perch did not create a pipeline execution attempt");
                }
                JsonObject statusUpdate = new JsonObject();
                statusUpdate.addProperty("pipeline_id", metadataId);
                statusUpdate.addProperty("group_id", groupId);
                statusUpdate.addProperty("status", "QUEUED");
                if (instanceId != null) {
                    statusUpdate.addProperty("instance_id", instanceId);
                    statusUpdate.addProperty(
                            "instance_provider",
                            capacityAdapter.provider().name());
                }
                statusUpdate.addProperty("pipeline_execution_id", pipelineExecutionId);
                if (groupRunId != null) {
                    statusUpdate.addProperty("group_execution_id", groupRunId);
                }
                JsonObject ownership = engineExecute(
                        "dittoe_swarm.pipeline.update_pipeline_status", statusUpdate);
                requireAcceptedOwnership(ownership, metadataId, pipelineExecutionId);

                // 5. Publish only after the canonical status row owns this exact attempt.
                // Runner listens on its own instance-ID queue (not the shared runnerQueue).
                String targetQueue = instanceId != null ? instanceId : runnerQueue;
                sendRunPipelineMessage(targetQueue, metadataId, groupId, projectId,
                    perchGroupId, groupRunId, pipelineName, baseDir, startTime,
                        customerId, principalId, instanceId, datamoverCredential, perchCredential,
                        pipelinePerch, capacityAdapter.provider(), capacity.shortLived());

                launched++;
            } catch (Exception e) {
                log.error("[swarm-provision] Failed pipeline {}", metadataId, e);
                if (isCapacityError(e)) {
                    resetPipelineToPending(groupId, groupRunId, metadataId);
                    for (int remainingIndex = pipelineIndex + 1; remainingIndex < pipelines.size(); remainingIndex++) {
                        JsonElement remaining = pipelines.get(remainingIndex);
                        if (!remaining.isJsonObject()) continue;
                        JsonObject remainingNode = normalizeReadyPipelineNode(remaining.getAsJsonObject());
                        JsonObject remainingData = remainingNode.has("data") && remainingNode.get("data").isJsonObject()
                                ? remainingNode.getAsJsonObject("data") : remainingNode;
                        String remainingId = optString(remainingData, "metadata_id");
                        if (remainingId == null) remainingId = optString(remainingNode, "id");
                        resetPipelineToPending(groupId, groupRunId, remainingId);
                    }
                    scheduleCapacityRetry(params, groupId, groupRunId, customerId, principalId);
                    log.warn("[swarm-provision] AWS runner capacity reached; deferred remaining pipelines");
                    break;
                }
                JsonObject fail = new JsonObject();
                fail.addProperty("pipeline_id", metadataId);
                fail.addProperty("group_id", groupId);
                fail.addProperty("status", "FAILED");
                failed++;
                if (pipelineExecutionId != null) {
                    fail.addProperty("pipeline_execution_id", pipelineExecutionId);
                }
                fail.addProperty("error", e.getMessage());
                if (groupRunId != null) {
                    fail.addProperty("group_execution_id", groupRunId);
                }
                try { engineExecute("dittoe_swarm.pipeline.update_pipeline_status", fail); }
                catch (Exception reportingFailure) {
                    log.error("[swarm-provision] Could not record dispatch failure for {}", metadataId, reportingFailure);
                }
                closeFailedDispatch(call, pipelinePerch, e);
            }
        }

        JsonObject result = new JsonObject();
        // Partial dispatch must not close a group while published work is still active.
        result.addProperty("success", failed == 0 || launched > 0);
        result.addProperty("launched", launched);
        result.addProperty("failed", failed);
        if (failed > 0) {
            result.addProperty("error", failed + " pipeline dispatch(es) failed before launch. See execution details.");
        }
        result.addProperty("group_id", groupId);
        result.addProperty("project_id", projectId);
        JsonArray ids = new JsonArray();
        instanceIds.forEach(ids::add);
        result.add("instance_ids", ids);
        return result;
    }

    private void scheduleCapacityRetry(
            JsonObject sourceParams,
            String groupId,
            String groupExecutionId,
            String customerId,
            String principalId) {
        String retryKey = groupId + ":" + groupExecutionId;
        int delaySeconds = Integer.parseInt(
                Environment.getInstance().get("SWARM_CAPACITY_RETRY_SECONDS", "30"));
        CAPACITY_RETRIES.computeIfAbsent(retryKey, ignored ->
                CAPACITY_RETRY_EXECUTOR.schedule(() -> {
                    CAPACITY_RETRIES.remove(retryKey);
                    JsonObject retryParams = sourceParams.deepCopy();
                    retryParams.addProperty("group_id", groupId);
                    retryParams.addProperty("group_execution_id", groupExecutionId);
                    if (customerId != null) retryParams.addProperty("customer_id", customerId);
                    if (principalId != null) retryParams.addProperty("principal_id", principalId);
                    ServiceCall retryCall = new ServiceCall(engine);
                    retryCall.setSource(ServiceCallSource.INTERNAL);
                    retryCall.setParams(retryParams);
                    try {
                        log.info("[swarm-provision] Retrying deferred group {} after EC2 capacity cooldown", groupId);
                        launchGroup(retryCall);
                    } catch (Exception retryError) {
                        log.error("[swarm-provision] Deferred capacity retry failed for group {}", groupId, retryError);
                    }
                }, delaySeconds, TimeUnit.SECONDS));
    }

    private int countActiveEc2Runners() {
        try {
            DescribeInstancesRequest request = DescribeInstancesRequest.builder()
                    .filters(
                            Filter.builder().name("tag:ManagedBy").values("ea-event-engine").build(),
                            Filter.builder().name("instance-state-name").values("pending", "running").build())
                    .build();
            Set<String> liveInstanceIds = new HashSet<>();
            getEc2Client().describeInstances(request).reservations().forEach(reservation ->
                    reservation.instances().forEach(instance -> liveInstanceIds.add(instance.instanceId())));
            if (liveInstanceIds.isEmpty()) {
                return 0;
            }

            try (Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
                 PreparedStatement statement = connection.prepareStatement("""
                         SELECT instance_id
                         FROM pipeline.pipeline_metadata_status
                         WHERE status IN ('QUEUED', 'PROVISIONING', 'RUNNING', 'HEARTBEAT')
                           AND instance_id IS NOT NULL
                         """)) {
                int active = 0;
                try (ResultSet resultSet = statement.executeQuery()) {
                    while (resultSet.next()) {
                        if (liveInstanceIds.contains(resultSet.getString("instance_id"))) {
                            active++;
                        }
                    }
                }
                return active;
            }
        } catch (Exception e) {
            log.warn("[swarm-provision] Could not count active runners; deferring launches: {}", e.getMessage());
            return Integer.MAX_VALUE;
        }
    }

    private int countActiveDockerPipelines(String dockerRunnerId) {
        if (isBlank(Environment.getInstance().get("DB_HOST"))) {
            return 0;
        }
        try (Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT count(*)
                     FROM pipeline.pipeline_metadata_status
                     WHERE status IN ('QUEUED', 'PROVISIONING', 'RUNNING', 'HEARTBEAT')
                       AND (instance_id = ? OR instance_provider = 'DOCKER')
                     """)) {
            statement.setString(1, dockerRunnerId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getInt(1) : 0;
            }
        } catch (Exception e) {
            log.warn("[swarm-provision] Could not count active local pipelines; deferring launches: {}",
                    e.getMessage());
            return Integer.MAX_VALUE;
        }
    }

    private boolean isCapacityError(Exception exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof Ec2Exception ec2Exception) {
                String message = ec2Exception.getMessage();
                String errorCode = ec2Exception.awsErrorDetails() != null
                        ? ec2Exception.awsErrorDetails().errorCode() : null;
                return "InstanceLimitExceeded".equals(errorCode)
                        || (message != null && message.contains("vCPU limit"));
            }
            current = current.getCause();
        }
        return false;
    }

    private void resetReadyPipelinesToPending(String groupId, String groupExecutionId, JsonArray pipelines) {
        for (JsonElement element : pipelines) {
            if (!element.isJsonObject()) continue;
            JsonObject node = normalizeReadyPipelineNode(element.getAsJsonObject());
            JsonObject data = node.has("data") && node.get("data").isJsonObject()
                    ? node.getAsJsonObject("data") : node;
            String metadataId = optString(data, "metadata_id");
            if (metadataId == null) metadataId = optString(node, "id");
            resetPipelineToPending(groupId, groupExecutionId, metadataId);
        }
    }

    private void resetPipelineToPending(String groupId, String groupExecutionId, String metadataId) {
        if (metadataId == null) return;
        JsonObject pending = new JsonObject();
        pending.addProperty("pipeline_id", metadataId);
        pending.addProperty("group_id", groupId);
        pending.addProperty("status", "PENDING");
        if (groupExecutionId != null) {
            pending.addProperty("group_execution_id", groupExecutionId);
        }
        try {
            engineExecute("dittoe_swarm.pipeline.update_pipeline_status", pending);
        } catch (Exception e) {
            log.warn("[swarm-provision] Could not defer pipeline {}: {}", metadataId, e.getMessage());
        }
    }

    private JsonObject normalizeReadyPipelineNode(JsonObject raw) {
        if (raw == null) {
            return new JsonObject();
        }

        if (raw.has("pipeline_metadata") && raw.get("pipeline_metadata").isJsonObject()) {
            JsonObject normalized = raw.getAsJsonObject("pipeline_metadata").deepCopy();
            String pmdId = optString(raw, "pmd_id");
            if (pmdId != null && !normalized.has("id")) {
                normalized.addProperty("id", pmdId);
            }
            return normalized;
        }

        return raw;
    }

    private void markReadyPipelinesFailed(String groupId, JsonArray pipelines, String message) {
        if (groupId == null || pipelines == null || pipelines.isEmpty()) {
            return;
        }

        for (JsonElement element : pipelines) {
            if (!element.isJsonObject()) {
                continue;
            }

            JsonObject node = normalizeReadyPipelineNode(element.getAsJsonObject());
            JsonObject data = node.has("data") && node.get("data").isJsonObject()
                    ? node.getAsJsonObject("data")
                    : node;
            String metadataId = optString(data, "metadata_id");
            if (metadataId == null) {
                metadataId = optString(node, "id");
            }
            if (metadataId == null) {
                continue;
            }

            JsonObject fail = new JsonObject();
            fail.addProperty("pipeline_id", metadataId);
            fail.addProperty("group_id", groupId);
            fail.addProperty("status", "FAILED");
            fail.addProperty("error", message);
            try {
                engineExecute("dittoe_swarm.pipeline.update_pipeline_status", fail);
                log.info("[swarm-provision] Marked pipeline {} FAILED after provisioning abort", metadataId);
            } catch (Exception e) {
                log.warn("[swarm-provision] Could not mark pipeline {} FAILED after provisioning abort: {}",
                        metadataId, e.getMessage());
            }
        }
    }

    private void ensurePendingStatuses(String groupId, String principalId) {
        if (groupId == null || groupId.isBlank()) {
            return;
        }
        try (Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection()) {
            boolean hasStatuses;
            try (PreparedStatement count = connection.prepareStatement("""
                    SELECT EXISTS (
                        SELECT 1
                        FROM pipeline.pipeline_metadata_status
                        WHERE group_id = ?::uuid
                    )
                    """)) {
                count.setString(1, groupId);
                try (ResultSet rs = count.executeQuery()) {
                    hasStatuses = rs.next() && rs.getBoolean(1);
                }
            }
            if (hasStatuses) {
                return;
            }

            log.info("[swarm-provision] Seeding missing PENDING statuses for group {}", groupId);
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO pipeline.pipeline_metadata_status
                        (group_id, pmd_id, status, started_by_id, retry_count)
                    SELECT m.group_id, m.id, 'PENDING', ?::uuid, 0
                    FROM (
                        SELECT DISTINCT ON (group_id, id)
                            group_id, id, is_deleted
                        FROM pipeline.pipeline_metadata_group_mapping
                        WHERE group_id = ?::uuid
                        ORDER BY group_id, id, updated_at DESC
                    ) m
                    WHERE m.is_deleted = false
                    ON CONFLICT (pmd_id, group_id) DO NOTHING
                    """)) {
                insert.setString(1, principalId);
                insert.setString(2, groupId);
                int seeded = insert.executeUpdate();
                log.info("[swarm-provision] Seeded {} pending statuses for group {}", seeded, groupId);
            }
        } catch (Exception e) {
            log.warn("[swarm-provision] Could not seed missing PENDING statuses for group {}: {}",
                    groupId, e.getMessage());
        }
    }

    private void resetRestartableStatuses(String groupId, String groupExecutionId) {
        if (groupId == null || groupId.isBlank()) {
            return;
        }

        try (Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection()) {
            try (PreparedStatement timedOut = connection.prepareStatement("""
                    UPDATE pipeline.pipeline_metadata_status
                    SET status = 'TIMED_OUT'
                    WHERE group_id = ?::uuid
                      AND group_execution_id = ?::uuid
                      AND status IN ('RUNNING', 'HEARTBEAT')
                      AND last_heartbeat_at < now() - interval '10 minutes'
                    """)) {
                timedOut.setString(1, groupId);
                timedOut.setString(2, groupExecutionId);
                int reconciled = timedOut.executeUpdate();
                if (reconciled > 0) {
                    log.warn("[swarm-provision] Reconciled {} stale runners to TIMED_OUT for group {} execution {}",
                            reconciled, groupId, groupExecutionId);
                }
            }

            try (PreparedStatement statement = connection.prepareStatement("""
                     UPDATE pipeline.pipeline_metadata_status
                     SET status = 'PENDING',
                         group_execution_id = ?::uuid,
                         last_heartbeat_at = NULL,
                         instance_provider = NULL,
                         instance_id = NULL,
                         pipeline_execution_id = NULL,
                         failure_code = NULL,
                         failure_message = NULL
                     WHERE group_id = ?::uuid
                     """)) {
                statement.setString(1, groupExecutionId);
                statement.setString(2, groupId);
                int reset = statement.executeUpdate();
                if (reset > 0) {
                    log.info("[swarm-provision] Bound and reset {} statuses for group {} execution {}",
                            reset, groupId, groupExecutionId);
                }
            }
        } catch (Exception e) {
            log.warn("[swarm-provision] Could not reset restartable statuses for group {}: {}", groupId, e.getMessage());
        }
    }

    private void closeFailedDispatch(ServiceCall call, JsonObject instrumentation, Exception failure) {
        if (instrumentation == null) return;
        String taskId = optString(instrumentation, "taskExecutionId");
        String jobId = optString(instrumentation, "jobExecutionId");
        if (taskId != null) {
            try {
                perchHelper().endTask(call, taskId, failure);
            } catch (Exception reportingFailure) {
                log.error("[swarm-provision] Could not close failed dispatch task {}", taskId, reportingFailure);
            }
        }
        if (jobId != null) {
            try {
                perchHelper().endJob(call, jobId, failure);
            } catch (Exception reportingFailure) {
                log.error("[swarm-provision] Could not close failed dispatch job {}", jobId, reportingFailure);
            }
        }
    }

    private void requireAcceptedOwnership(JsonObject result, String metadataId, String attemptId) {
        boolean failed = result == null
                || (result.has("success") && !result.get("success").getAsBoolean())
                || (result.has("accepted") && !result.get("accepted").getAsBoolean());
        if (failed) {
            String reason = result == null ? "missing response" : optString(result, "reason");
            if (reason == null && result != null) reason = optString(result, "error");
            throw new IllegalStateException("Could not persist ownership for pipeline " + metadataId
                    + " attempt " + attemptId + ": " + (reason == null ? "rejected" : reason));
        }
    }

    public static int reconcileStaleExecutions(Duration provisioningTimeout, Duration heartbeatTimeout) {
        try (Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE pipeline.pipeline_metadata_status
                     SET status = 'TIMED_OUT',
                         failure_code = CASE
                             WHEN status = 'QUEUED' THEN 'DISPATCH_CONFIRMATION_LOST'
                             ELSE 'WORKER_LOST_UNKNOWN_EFFECTS'
                         END,
                         failure_message = CASE
                             WHEN status = 'QUEUED'
                                 THEN 'Runner command delivery was not confirmed before the dispatch lease expired.'
                             ELSE 'Runner heartbeat expired; external write effects may be incomplete.'
                         END,
                         finished_at = now(),
                         updated_at = now(),
                         status_version = status_version + 1
                     WHERE (
                         status IN ('QUEUED', 'PROVISIONING')
                         AND COALESCE(last_heartbeat_at, queued_at, provisioning_at, updated_at)
                             < now() - (? * interval '1 second')
                     ) OR (
                         status IN ('RUNNING', 'HEARTBEAT')
                         AND last_heartbeat_at < now() - (? * interval '1 second')
                     )
                     """)) {
            statement.setLong(1, provisioningTimeout.toSeconds());
            statement.setLong(2, heartbeatTimeout.toSeconds());
            return statement.executeUpdate();
        } catch (Exception e) {
            log.warn("[swarm-watchdog] Could not reconcile stale executions: {}", e.getMessage());
            return 0;
        }
    }

    private String resolveGroupCustomerId(String groupId, String projectId) {
        if (groupId == null || groupId.isBlank() || projectId == null || projectId.isBlank()) {
            return null;
        }

        try (Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT customer_id::text
                     FROM pipeline.pipeline_metadata_group
                     WHERE id = ?::uuid
                       AND project_id = ?::uuid
                     """)) {
            statement.setString(1, groupId);
            statement.setString(2, projectId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    String customerId = resultSet.getString(1);
                    if (customerId != null && !customerId.isBlank()) {
                        log.info("[swarm-provision] Resolved customer_id={} from pipeline_metadata_group {}", customerId, groupId);
                        return customerId;
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[swarm-provision] Could not resolve customer_id for group {}: {}", groupId, e.getMessage());
        }

        return null;
    }

    // ------------------------------------------------------------------
    // EFS + PMD
    // ------------------------------------------------------------------

    protected String prepareEfs(String efsMountPath, String customerId, String projectId, String groupId,
                              String groupExecutionId,
                              String startTime, String metadataId) {
        // Normalise mount path (strip trailing slash to avoid double-slash joins)
        String mountBase = efsMountPath.endsWith("/")
                ? efsMountPath.substring(0, efsMountPath.length() - 1) : efsMountPath;

        // Base: {efs}/customers/{cid}/orchestrations/{gid}/{geid}/pipelines/
        String baseDirPath = String.join("/", mountBase, "customers",
                safe(customerId), "orchestrations", safe(groupId),
                safe(groupExecutionId), "pipelines");

        String pipelineRuntimeKey = pipelineRuntimeKey(metadataId);

        // Full run dir: .../{pipelineMetadataId}/{startTime}/
        String runDir = baseDirPath + "/" + pipelineRuntimeKey + "/" + startTime;
        try {
            Set<PosixFilePermission> perms = PosixFilePermissions.fromString("rwxrwxrwx");
            FileAttribute<Set<PosixFilePermission>> attr = PosixFilePermissions.asFileAttribute(perms);
            Files.createDirectories(Path.of(runDir), attr);
            log.info("[swarm-provision] Created EFS dir: {}", runDir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create pipeline workspace " + runDir, e);
        }

        // Download PMD to {baseDirPath}/{pipelineMetadataId}/pmd.json
        downloadPmdToEfs(metadataId, customerId, projectId, baseDirPath, pipelineRuntimeKey);

        return baseDirPath;
    }

    private void downloadPmdToEfs(
            String metadataId,
            String customerId,
            String projectId,
            String baseDir,
            String pipelineRuntimeKey) {
        try {
            JsonObject pmdParams = new JsonObject();
            pmdParams.addProperty("id", metadataId);
            if (customerId != null) pmdParams.addProperty("customer_id", customerId);
            pmdParams.addProperty("project_id", projectId);
            JsonObject pmdResult = engineExecute("dittoe_swarm.pipeline.get_pipeline_metadata", pmdParams);

            if (pmdResult != null && pmdResult.has("pipeline_metadata")
                    && !pmdResult.get("pipeline_metadata").isJsonNull()) {

                // Unwrap {"data": {...}} if present
                JsonObject unwrapped = pmdResult;
                if (unwrapped.has("data") && unwrapped.get("data").isJsonObject()
                        && unwrapped.getAsJsonObject("data").has("pipeline_metadata")) {
                    unwrapped = unwrapped.getAsJsonObject("data");
                }

                JsonObject pmd = unwrapped.get("pipeline_metadata").getAsJsonObject();

                normalizeServerTypes(pmd);

                // Decrypt server credentials â€” DB returns them encrypted
                decryptPmdServers(unwrapped, pmd);

                String pmdJson = pmd.toString();
                Path pmdPath = Path.of(baseDir, pipelineRuntimeKey, "pmd.json");
                Files.createDirectories(pmdPath.getParent());
                Files.writeString(pmdPath, pmdJson,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                log.info("[swarm-provision] PMD saved: {}", pmdPath);
            } else {
                throw new IllegalStateException("No pipeline metadata returned for id=" + metadataId);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Could not provision pipeline metadata for id=" + metadataId, e);
        }
    }

    static boolean shouldInitializeExecution(JsonObject params) {
        return params == null
                || !params.has("continuation")
                || params.get("continuation").isJsonNull()
                || !params.get("continuation").getAsBoolean();
    }

    static void normalizeServerTypes(JsonObject pmd) {
        normalizeServerType(pmd, "sourceResourceToProcess");
        normalizeServerType(pmd, "targetResourceToProcess");
    }

    private static void normalizeServerType(JsonObject pmd, String resourceName) {
        if (pmd == null || !pmd.has(resourceName) || !pmd.get(resourceName).isJsonObject()) {
            return;
        }

        JsonObject resource = pmd.getAsJsonObject(resourceName);
        if (!resource.has("server") || !resource.get("server").isJsonObject()) {
            return;
        }

        JsonObject server = resource.getAsJsonObject("server");
        if (!server.has("type") || server.get("type").isJsonNull()) {
            return;
        }

        String normalizedType = switch (server.get("type").getAsString().trim().toLowerCase(Locale.ROOT)) {
            case "stream" -> "Stream";
            case "api" -> "API";
            case "file" -> "File";
            case "database" -> "Database";
            default -> null;
        };
        if (normalizedType != null) {
            server.addProperty("type", normalizedType);
        }
    }

    /**
     * Decrypts encrypted server credentials in the PMD.
     * The DB stores connection details (s3AccessKey, s3SecretKey, passwords, etc.)
     * encrypted with SECRET_KEY / MASTER_SECRET_KEY. The engine expects plaintext.
     */
    private void decryptPmdServers(JsonObject pmdResult, JsonObject pmd) {
        try {
            String secretKey = Environment.getInstance().get("SECRET_KEY");
            if (secretKey == null || secretKey.isBlank()) {
                secretKey = Environment.getInstance().get("MASTER_SECRET_KEY");
            }
            if (secretKey == null || secretKey.isBlank()) {
                log.warn("[swarm-provision] No SECRET_KEY or MASTER_SECRET_KEY â€” skipping PMD decryption");
                return;
            }

            // Get supported server IDs to look up which fields are protected
            int sourceSupportedServerId = pmdResult.has("source_supported_server_id")
                    ? pmdResult.get("source_supported_server_id").getAsInt() : -1;
            int targetSupportedServerId = pmdResult.has("target_supported_server_id")
                    ? pmdResult.get("target_supported_server_id").getAsInt() : -1;

            if (pmd.has("sourceResourceToProcess")) {
                JsonObject sourceServer = pmd.getAsJsonObject("sourceResourceToProcess")
                        .getAsJsonObject("server");
                decryptServerFields(sourceServer, sourceSupportedServerId, secretKey);
            }
            if (pmd.has("targetResourceToProcess")) {
                JsonObject targetServer = pmd.getAsJsonObject("targetResourceToProcess")
                        .getAsJsonObject("server");
                decryptServerFields(targetServer, targetSupportedServerId, secretKey);
            }
        } catch (Exception e) {
            log.error("[swarm-provision] Error decrypting PMD servers", e);
        }
    }

    private void decryptServerFields(JsonObject server, int supportedServerId, String secretKey) {
        if (server == null || !server.has("connectionDetails")) return;

        Set<String> protectedFields = new LinkedHashSet<>(getProtectedFields(supportedServerId));
        protectedFields.addAll(List.of("host", "username", "user", "password"));

        JsonObject connectionDetails = server.getAsJsonObject("connectionDetails");
        javax.crypto.SecretKey key = CryptoUtils.createKeyFromString(secretKey);

        for (String field : protectedFields) {
            if (connectionDetails.has(field) && !connectionDetails.get(field).isJsonNull()) {
                String encrypted = connectionDetails.get(field).getAsString();
                try {
                    String decrypted = CryptoUtils.decrypt(encrypted, key);
                    connectionDetails.addProperty(field, decrypted);
                    log.debug("[swarm-provision] Decrypted field: {}", field);
                } catch (RuntimeException plaintextOrIncompatibleValue) {
                    log.trace("[swarm-provision] Protected field {} was not AES encrypted; leaving it unchanged",
                            field);
                }
            }
        }
    }

    private List<String> getProtectedFields(int supportedServerId) {
        try {
            JsonObject params = new JsonObject();
            params.addProperty("supported_server_id", supportedServerId);
            JsonObject result = engineExecute("connector.get_protected_fields", params);

            JsonArray arr;
            if (result.has("data") && result.get("data").isJsonArray()) {
                arr = result.getAsJsonArray("data");
            } else {
                return List.of();
            }

            List<String> fields = new ArrayList<>();
            for (JsonElement el : arr) {
                fields.add(el.getAsString());
            }
            return fields;
        } catch (Exception e) {
            log.error("[swarm-provision] Failed to get protected fields for serverId={}", supportedServerId, e);
            return List.of();
        }
    }

    // ------------------------------------------------------------------
    // EC2 launch
    // ------------------------------------------------------------------

    private String launchEc2Instance(String metadataId, String pipelineName, String amiId) {
        Environment env = Environment.getInstance();

        String instanceType = env.get("SWARM_EC2_INSTANCE_TYPE", "t3.small");
        String securityGroup = env.get("SWARM_EC2_SECURITY_GROUP");
        String iamRole = env.get("SWARM_EC2_IAM_ROLE");
        String keyName = env.get("SWARM_EC2_KEY_NAME");
        String subnetId = env.get("SWARM_EC2_SUBNET_ID");
        int volumeSize = Integer.parseInt(env.get("SWARM_EC2_VOLUME_SIZE", "8"));

        String userData = buildUserData();

        Tag nameTag = Tag.builder().key("Name")
                .value("dittoe-runner-" + (pipelineName != null ? pipelineName : metadataId))
                .build();
        Tag pipelineTag = Tag.builder().key("PipelineMetadataId").value(metadataId).build();
        Tag managedTag = Tag.builder().key("ManagedBy").value("ea-event-engine").build();

        RunInstancesRequest.Builder builder = RunInstancesRequest.builder()
                .imageId(amiId)
                .instanceType(InstanceType.fromValue(instanceType))
                .securityGroupIds(securityGroup)
                .maxCount(1).minCount(1)
                .tagSpecifications(TagSpecification.builder()
                        .resourceType(ResourceType.INSTANCE)
                        .tags(nameTag, pipelineTag, managedTag)
                        .build())
                .userData(userData)
                .instanceInitiatedShutdownBehavior(ShutdownBehavior.TERMINATE)
                .blockDeviceMappings(BlockDeviceMapping.builder()
                        .deviceName("/dev/xvda")
                        .ebs(EbsBlockDevice.builder()
                                .volumeSize(volumeSize)
                                .volumeType(VolumeType.GP3)
                                .deleteOnTermination(true)
                                .build())
                        .build());

        if (!isBlank(keyName)) builder.keyName(keyName);
        if (!isBlank(iamRole)) {
            builder.iamInstanceProfile(
                    IamInstanceProfileSpecification.builder().name(iamRole).build());
        }
        if (!isBlank(subnetId)) builder.subnetId(subnetId);

        RunInstancesResponse response = getEc2Client().runInstances(builder.build());

        if (response.hasInstances() && !response.instances().isEmpty()) {
            String instanceId = response.instances().get(0).instanceId();
            log.info("[swarm-provision] Launched EC2 {} for pipeline {}", instanceId, metadataId);
            return instanceId;
        }

        log.error("[swarm-provision] RunInstances returned no instances");
        return null;
    }

    // ------------------------------------------------------------------
    // Userdata template - loaded from plugin classpath, placeholders
    // replaced with env values, then Base64-encoded for EC2 API.
    // ------------------------------------------------------------------

    private String buildUserData() {
        Environment env = Environment.getInstance();
        Map<String, String> ph = new LinkedHashMap<>();

        // Artemis / AMQ
        String brokerUrl = env.get("JMS_BROKER_URL", "tcp://localhost:61616");
        String port = brokerUrl.substring(brokerUrl.lastIndexOf(':') + 1);
        String configuredBrokerHost = env.get("SWARM_AMQ_HOST", "");
        String brokerHost = !isBlank(configuredBrokerHost)
            ? configuredBrokerHost
            : extractBrokerHost(brokerUrl, "localhost");
        ph.put("%AMQ_HOST%",       brokerHost);
        ph.put("%AMQ_PORT%",       port);
        ph.put("%AMQ_QUEUE_NAME%", env.get("SWARM_RUNNER_QUEUE", "swarm.runner.commands"));
        ph.put("%AMQ_STATUS_QUEUE_NAME%", env.get("SWARM_CONTROLLER_QUEUE", "swarm.controller.commands"));
        ph.put("%AMQ_USERNAME%",   env.get("JMS_USERNAME", ""));
        ph.put("%AMQ_PASSWORD%",   env.get("JMS_PASSWORD", ""));
        ph.put("%AMQ_TOPIC_NAME%", env.get("JMS_TOPIC_NAME", "pipeline-topic"));

        // AWS
        ph.put("%REGION_NAME%",    env.get("AWS_REGION", "us-east-1"));
        ph.put("%S3_BUCKET_NAME%", env.get("S3_BUCKET_NAME", ""));

        // URIs
        ph.put("%INSTRUMENTATION_URI%",     instrumentationUri(env));
        ph.put("%METADATA_REPOSITORY_URI%", env.get("METADATA_REPOSITORY_URI", ""));

        // Runner DB (SWARM profile â€” decrypted by Environment)
        ph.put("%DB_SERVER_NAME%",   env.get("SWARM.DB_HOST", ""));
        ph.put("%DB_PORT_NUMBER%",   env.get("SWARM.DB_PORT", "5432"));
        ph.put("%DB_USERNAME%",      env.get("SWARM.DB_USERNAME", ""));
        ph.put("%DB_PASSWORD%",      env.get("SWARM.DB_PASSWORD", ""));
        ph.put("%DB_DATABASE_NAME%", env.get("SWARM.DB_NAME", ""));
        ph.put("%SECRET_KEY%",       env.get("MASTER_SECRET_KEY", ""));

        // Pipeline defaults
        ph.put("%PIPELINE_THREADS%",      env.get("PIPELINE_THREADS", "5"));
        ph.put("%LOG_STREAM_INTERVAL%",   env.get("LOG_STREAM_INTERVAL", "200"));
        ph.put("%DITTOE_SWARM_TEMP_DIRECTORY%",
                env.get("EFS_MOUNT_PATH", "/tmp") + "/tmp");

        // EFS
        ph.put("%EFS_FILE_SYSTEM_ID%",  env.get("EFS_FILE_SYSTEM_ID", ""));
        ph.put("%EFS_MOUNT_POINT%",     env.get("EFS_MOUNT_PATH", "/mnt/efs"));
        ph.put("%EFS_ACCESS_POINT_ID%", env.get("EFS_ACCESS_POINT_ID", ""));

        // Console service (engine host)
        ph.put("%CONSOLE_SERVICE_HOST%",     brokerHost);
        ph.put("%CONSOLE_SERVICE_LOG_PORT%", env.get("CONSOLE_SERVICE_LOG_PORT", "4560"));

        // Apply to template
        String tpl = loadUserdataTemplate();
        for (Map.Entry<String, String> e : ph.entrySet()) {
            String val = e.getValue() != null ? e.getValue() : "";
            // Shell-safe escaping (matches legacy Ec2InstanceManager)
            String escaped = val.replace("'", "'\\''")
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("$", "\\$");
            tpl = tpl.replace(e.getKey(), escaped);
        }

        return Base64.getEncoder().encodeToString(tpl.getBytes(StandardCharsets.UTF_8));
    }

    private String instrumentationUri(Environment env) {
        String explicit = firstNonBlank(
                env.get("PERCH_INSTRUMENTATION_URI", ""),
                env.get("SWARM_INSTRUMENTATION_URI", ""),
                env.get("EA_INSTRUMENTATION_URI", ""));
        if (explicit != null) {
            return normalizeInstrumentationBase(explicit);
        }

        String backendBase = firstNonBlank(
                env.get("EA_BACKEND_URI", ""),
                env.get("EVENT_MANAGER_PUBLIC_BASE_URL", ""));
        if (backendBase != null) {
            return trimTrailingSlash(backendBase) + "/ea-console";
        }

        return DEFAULT_INSTRUMENTATION_URI;
    }

    private String normalizeInstrumentationBase(String uri) {
        String normalized = trimTrailingSlash(uri);
        if (normalized.endsWith("/event")) {
            normalized = normalized.substring(0, normalized.length() - "/event".length());
        }
        if (normalized.endsWith("/production")) {
            return normalized.substring(0, normalized.length() - "/production".length()) + "/ea-console";
        }
        return normalized;
    }

    private String trimTrailingSlash(String value) {
        String trimmed = value == null ? "" : value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private String extractBrokerHost(String brokerUrl, String fallbackHost) {
        if (brokerUrl == null || brokerUrl.isBlank()) {
            return fallbackHost;
        }

        int schemeIdx = brokerUrl.indexOf("://");
        int hostStart = schemeIdx >= 0 ? schemeIdx + 3 : 0;
        int hostEnd = brokerUrl.lastIndexOf(':');

        if (hostEnd <= hostStart) {
            return fallbackHost;
        }

        String host = brokerUrl.substring(hostStart, hostEnd);
        if (isLoopbackHost(host) && !isBlank(fallbackHost) && !isLoopbackHost(fallbackHost)) {
            return fallbackHost;
        }
        return host.isBlank() ? fallbackHost : host;
    }

    private boolean isLoopbackHost(String host) {
        return "localhost".equalsIgnoreCase(host)
                || "127.0.0.1".equals(host)
                || "::1".equals(host);
    }

    // ------------------------------------------------------------------
    // Queue message â€” matches legacy runner envelope format
    // ------------------------------------------------------------------

    private void sendRunPipelineMessage(String queueName, String metadataId,
                                        String groupId, String projectId,
                                        String groupInstrumentationId, String groupExecutionId,
                                        String pipelineName, String baseDir,
                                        String startTime, String customerId,
                                        String principalId, String instanceId,
                                        String datamoverApiKey, String perchApiKey,
                                        JsonObject pipelinePerch) {
        RunnerExecutionContext.Provider provider = RunnerExecutionContext
                .resolve(new JsonObject(), Environment.getInstance())
                .provider();
        sendRunPipelineMessage(
                queueName, metadataId, groupId, projectId, groupInstrumentationId, groupExecutionId,
                pipelineName, baseDir, startTime, customerId, principalId, instanceId,
                new RunnerCredential(null, datamoverApiKey),
                new RunnerCredential(null, perchApiKey),
                pipelinePerch,
                provider,
                provider == RunnerExecutionContext.Provider.EC2);
    }

    private void sendRunPipelineMessage(String queueName, String metadataId,
                                        String groupId, String projectId,
                                        String groupInstrumentationId, String groupExecutionId,
                                        String pipelineName, String baseDir,
                                        String startTime, String customerId,
                                        String principalId, String instanceId,
                                        RunnerCredential datamoverCredential,
                                        RunnerCredential perchCredential,
                                        JsonObject pipelinePerch,
                                        RunnerExecutionContext.Provider runnerProvider,
                                        boolean shortLived) {
        QueueProducer producer = engine.getPluginContext() != null
                ? engine.getPluginContext().getService(QueueProducer.class) : null;
        if (producer == null) {
            log.warn("[swarm-provision] QueueProducer unavailable â€” skipping queue message");
            return;
        }

        JsonObject message = new JsonObject();
        message.addProperty("serviceType", "pipeline.execute");

        JsonObject p = new JsonObject();
        if (instanceId != null) p.addProperty("instanceId", instanceId);
        p.addProperty("pipelineMetadataGroupId", groupId);
        p.addProperty("pipelineMetadataId", metadataId);
        p.addProperty("groupExecutionId", groupExecutionId);
        p.addProperty("projectId", projectId);
        p.addProperty("shortLived", shortLived);
        p.addProperty("instanceProvider", runnerProvider.name());
        if (baseDir != null) p.addProperty("baseDir", baseDir);
        if (pipelineName != null) p.addProperty("pipelineName", pipelineName);
        p.addProperty("startTime", startTime);

        JsonObject instr = new JsonObject();
        if (customerId != null) instr.addProperty("customerId", customerId);
        if (principalId != null) {
            instr.addProperty("principalId", principalId);
            instr.addProperty("userId", principalId);
        }
        if (groupInstrumentationId != null) instr.addProperty("pipelineGroupInstrumentationId", groupInstrumentationId);
        if (groupExecutionId != null) instr.addProperty("pipelineGroupExecutionId", groupExecutionId);
        if (datamoverCredential != null && datamoverCredential.hasKey()) {
            instr.addProperty("runnerDatamoverApiKey", datamoverCredential.key());
            instr.addProperty("userDatamoverApiKey", datamoverCredential.key());
            if (datamoverCredential.id() != null) {
                instr.addProperty("runnerDatamoverCredentialId", datamoverCredential.id());
            }
        }
        if (perchCredential != null && perchCredential.hasKey()) {
            instr.addProperty("runnerPerchApiKey", perchCredential.key());
            instr.addProperty("userPerchApiKey", perchCredential.key());
            if (perchCredential.id() != null) {
                instr.addProperty("runnerPerchCredentialId", perchCredential.id());
            }
        }

        JsonArray pipelines = new JsonArray();
        if (pipelinePerch != null) {
            JsonObject pipeline = new JsonObject();
            pipeline.addProperty("metadataId", metadataId);
            String jobId = optString(pipelinePerch, "jobId");
            String jobExecId = optString(pipelinePerch, "jobExecutionId");
            if (jobExecId != null) p.addProperty("pipelineExecutionId", jobExecId);
            String taskId = optString(pipelinePerch, "taskId");
            String taskExecId = optString(pipelinePerch, "taskExecutionId");
            if (jobId != null) pipeline.addProperty("instrumentationId", jobId);
            if (jobExecId != null) pipeline.addProperty("executionId", jobExecId);
            JsonArray tasks = new JsonArray();
            if (taskId != null) {
                JsonObject task = new JsonObject();
                task.addProperty("name", "Pipeline Queued");
                task.addProperty("instrumentationId", taskId);
                if (taskExecId != null) task.addProperty("executionId", taskExecId);
                tasks.add(task);
            }
            pipeline.add("tasks", tasks);
            pipelines.add(pipeline);
        }
        instr.add("pipelines", pipelines);
        p.add("instrumentation", instr);

        message.add("params", p);

        validateRunnerContract(p);

        String messageJson = message.toString();
        producer.send(queueName, messageJson.getBytes(StandardCharsets.UTF_8), Map.of());
        log.info("[swarm-provision] Queued pipeline.execute for {} on {}", metadataId, queueName);
    }

    private void validateRunnerContract(JsonObject params) {
        requireString(params, "instanceId");
        requireString(params, "pipelineMetadataGroupId");
        requireString(params, "pipelineMetadataId");
        requireString(params, "groupExecutionId");
        requireString(params, "pipelineExecutionId");
        requireString(params, "baseDir");
        requireString(params, "pipelineName");
        requireString(params, "startTime");
        if (!params.has("shortLived")) {
            throw new IllegalStateException("runner payload missing shortLived");
        }

        JsonObject instr = requireObject(params, "instrumentation");
        requireString(instr, "customerId");
        requireString(instr, "principalId");
        requireString(instr, "userDatamoverApiKey");
        requireString(instr, "userPerchApiKey");
        requireString(instr, "pipelineGroupInstrumentationId");
        requireString(instr, "pipelineGroupExecutionId");
        if (!params.get("groupExecutionId").getAsString()
                .equals(instr.get("pipelineGroupExecutionId").getAsString())) {
            throw new IllegalStateException("runner payload group execution identity mismatch");
        }

        JsonArray pipelines = requireArray(instr, "pipelines");
        if (pipelines.isEmpty()) {
            throw new IllegalStateException("runner payload missing instrumentation pipelines");
        }
        for (JsonElement element : pipelines) {
            if (!element.isJsonObject()) {
                throw new IllegalStateException("runner payload pipeline instrumentation must be an object");
            }
            JsonObject pipeline = element.getAsJsonObject();
            requireString(pipeline, "metadataId");
            requireString(pipeline, "instrumentationId");
            requireString(pipeline, "executionId");
            if (params.get("pipelineMetadataId").getAsString().equals(
                    pipeline.get("metadataId").getAsString())
                    && !params.get("pipelineExecutionId").getAsString().equals(
                            pipeline.get("executionId").getAsString())) {
                throw new IllegalStateException("runner payload pipeline execution identity mismatch");
            }
            JsonArray tasks = requireArray(pipeline, "tasks");
            if (tasks.isEmpty()) {
                throw new IllegalStateException("runner payload missing task instrumentation");
            }
            for (JsonElement taskElement : tasks) {
                if (!taskElement.isJsonObject()) {
                    throw new IllegalStateException("runner payload task instrumentation must be an object");
                }
                JsonObject task = taskElement.getAsJsonObject();
                requireString(task, "name");
                requireString(task, "instrumentationId");
                requireString(task, "executionId");
            }
        }
    }

    private JsonObject requireObject(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonObject()) {
            throw new IllegalStateException("runner payload missing object " + key);
        }
        return object.getAsJsonObject(key);
    }

    private JsonArray requireArray(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonArray()) {
            throw new IllegalStateException("runner payload missing array " + key);
        }
        return object.getAsJsonArray(key);
    }

    private void requireString(JsonObject object, String key) {
        if (!object.has(key) || object.get(key).isJsonNull()
                || object.get(key).getAsString() == null
                || object.get(key).getAsString().isBlank()) {
            throw new IllegalStateException("runner payload missing " + key);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Ec2Client getEc2Client() {
        if (ec2Client == null) {
            synchronized (this) {
                if (ec2Client == null) {
                    ec2Client = Ec2Client.create();
                }
            }
        }
        return ec2Client;
    }

    private String loadUserdataTemplate() {
        if (userdataTemplate == null) {
            try (InputStream is = getClass().getClassLoader().getResourceAsStream("userdata.sh")) {
                if (is == null) throw new IllegalStateException("userdata.sh not found in plugin classpath");
                userdataTemplate = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new RuntimeException("Failed to read userdata.sh", e);
            }
        }
        return userdataTemplate;
    }

    private String resolvePerchGroupUnitId(ServiceCall call, String customerId, String groupExecutionId) {
        if (isBlank(customerId) || isBlank(groupExecutionId)) {
            return null;
        }
        try {
            return perchHelper().instrumentUnitIdForExecution(call, customerId, groupExecutionId);
        } catch (Exception e) {
            log.warn("[swarm-provision] Could not resolve Perch group unit for execution {}: {}",
                    groupExecutionId, e.getMessage());
            return null;
        }
    }

    private JsonArray extractPipelines(JsonObject params) {
        JsonElement dag = params.get("dag");
        if (dag == null) return null;

        // DAG may be a raw array (from DB function) or wrapped in an object
        if (dag.isJsonArray()) return dag.getAsJsonArray();
        if (dag.isJsonObject()) {
            JsonObject dagObj = dag.getAsJsonObject();
            if (dagObj.has("data") && dagObj.get("data").isJsonArray()) {
                return dagObj.getAsJsonArray("data");
            }
            // Single-element result may wrap the array under "result"
            if (dagObj.has("result") && dagObj.get("result").isJsonArray()) {
                return dagObj.getAsJsonArray("result");
            }
        }
        return null;
    }

    /**
     * Resolves or creates the Perch instrumentation units (job + "Pipeline Queued" task)
     * for a pipeline, then starts both executions.  Returns a JsonObject with keys:
     * {@code jobId}, {@code taskId}, {@code jobExecutionId}, {@code taskExecutionId}.
     * Returns {@code null} if the job ID cannot be resolved.
     */
    private JsonObject buildPipelinePerchInstr(ServiceCall call,
                                               String pipelineName, String perchJobId,
                                               String perchGroupId, String groupExecutionId,
                                               String customerId, String artifactDirectory) {
        try {
            PerchHelper perch = perchHelper();
            UnitMetadata pipelineMetadata = new UnitMetadata(
                    PerchHelper.APPLICATION_DITTOE,
                    PerchHelper.SYSTEM_EVERYARROW,
                    "DITTOE pipeline execution");
            UnitMetadata queuedTaskMetadata = new UnitMetadata(
                    PerchHelper.APPLICATION_DITTOE,
                    PerchHelper.SYSTEM_EVERYARROW,
                    "Pipeline Enqueued for Execution");

            String jobId = perchJobId;
            if (jobId != null) {
                try {
                    JsonObject job = perch.getJob(call, customerId, jobId);
                    if (optString(job, "job_id") == null) {
                        log.warn("[swarm-provision] Ignoring stale Perch job id for pipeline '{}': {}", pipelineName, jobId);
                        jobId = null;
                    }
                } catch (Exception e) {
                    log.warn("[swarm-provision] Ignoring stale Perch job id for pipeline '{}': {}", pipelineName, e.getMessage());
                    jobId = null;
                }
            }
            if (jobId == null && pipelineName != null && perchGroupId != null && customerId != null) {
                jobId = perch.resolveOrCreateJob(call, customerId, perchGroupId, pipelineName, pipelineMetadata);
                log.info("[swarm-provision] Resolved Perch job '{}' -> {}", pipelineName, jobId);
            }

            if (jobId == null) {
                log.warn("[swarm-provision] Cannot resolve Perch job for pipeline '{}' - skipping instrumentation", pipelineName);
                return null;
            }

            String taskId = perch.resolveOrCreateTask(call, customerId, jobId, "Pipeline Queued", queuedTaskMetadata);
            log.info("[swarm-provision] Resolved Perch task 'Pipeline Queued' -> {}", taskId);

            String jobExecutionId = null;
            if (groupExecutionId != null) {
                try {
                    jobExecutionId = perch.startJob(call, customerId, jobId, groupExecutionId, artifactDirectory);
                    log.info("[swarm-provision] Started Perch job {} -> execId={}", jobId, jobExecutionId);
                } catch (Exception e) {
                    log.warn("[swarm-provision] Could not start Perch job {}: {}", jobId, e.getMessage());
                }
            }

            String taskExecutionId = null;
            if (taskId != null && jobExecutionId != null) {
                try {
                    taskExecutionId = perch.startTask(call, customerId, taskId, jobExecutionId);
                    log.info("[swarm-provision] Started Perch task {} -> execId={}", taskId, taskExecutionId);
                } catch (Exception e) {
                    log.warn("[swarm-provision] Could not start Perch task {}: {}", taskId, e.getMessage());
                }
            }

            JsonObject result = new JsonObject();
            result.addProperty("jobId", jobId);
            if (taskId != null) result.addProperty("taskId", taskId);
            if (jobExecutionId != null) result.addProperty("jobExecutionId", jobExecutionId);
            if (taskExecutionId != null) result.addProperty("taskExecutionId", taskExecutionId);
            return result;

        } catch (Exception e) {
            log.warn("[swarm-provision] buildPipelinePerchInstr failed for '{}': {}", pipelineName, e.getMessage());
            return null;
        }
    }

    private RunnerCredential createRunnerCredential(String principalId, String customerId, String consoleId, String name) {
        if (principalId == null) return null;
        try {
            JsonObject request = new JsonObject();
            request.addProperty("principal_id", principalId);
            if (customerId != null) {
                request.addProperty("customer_id", customerId);
            }
            if (consoleId != null) {
                request.addProperty("console_id", consoleId);
            }
            request.addProperty("name", name);
            request.addProperty("expires_in_hours", 5);

            JsonObject result = engineExecute(API_KEY_CREATE_SERVICE, request);
            String key = extractApiKey(result);
            if (key == null) {
                log.warn("[swarm-provision] Security did not return one-time runner key for principalId={} consoleId={}: {}",
                        principalId, consoleId, result);
                return null;
            }
            return new RunnerCredential(extractString(result, "id"), key);
        } catch (Exception e) {
            log.warn("[swarm-provision] Failed to create runner credential for principalId={} consoleId={}: {}",
                    principalId, consoleId, e.getMessage());
            return null;
        }
    }

    private String runnerCredentialName(String scope, String groupRunId) {
        String suffix = groupRunId == null || groupRunId.isBlank()
                ? UUID.randomUUID().toString()
                : groupRunId;
        String compact = suffix.replace("-", "");
        return "swarm-" + scope + "-" + compact.substring(0, Math.min(compact.length(), 12));
    }

    private String extractApiKey(JsonObject result) {
        if (result == null) return null;
        if (result.has("api_key") && result.get("api_key").isJsonObject()) {
            JsonObject apiKeyObj = result.getAsJsonObject("api_key");
            if (apiKeyObj.has("key") && !apiKeyObj.get("key").isJsonNull()) return apiKeyObj.get("key").getAsString();
            if (apiKeyObj.has("value") && !apiKeyObj.get("value").isJsonNull()) return apiKeyObj.get("value").getAsString();
        }
        if (result.has("key") && !result.get("key").isJsonNull()) return result.get("key").getAsString();
        if (result.has("value") && !result.get("value").isJsonNull()) return result.get("value").getAsString();
        if (result.has("data") && result.get("data").isJsonObject()) {
            return extractApiKey(result.getAsJsonObject("data"));
        }
        return null;
    }

    private String requestPrincipalId(ServiceCall call, JsonObject params) {
        if (call != null && call.getSecurityContext() != null) {
            String principalId = securityContextValue(call.getSecurityContext(), "getPrincipalId");
            if (principalId != null) {
                return principalId;
            }
        }
        String principalId = optString(params, "principal_id");
        if (principalId != null) {
            return principalId;
        }
        if (params != null && params.has("_security") && params.get("_security").isJsonObject()) {
            JsonObject security = params.getAsJsonObject("_security");
            principalId = optString(security, "principal_id");
            if (principalId != null) {
                return principalId;
            }
        }
        String legacyPrincipalId = firstNonBlank(
                optString(params, "userId"),
                optString(params, "user_id"),
                params != null && params.has("_security") && params.get("_security").isJsonObject()
                        ? optString(params.getAsJsonObject("_security"), "user_id")
                        : null,
                call != null && call.getSecurityContext() != null
                        ? securityContextValue(call.getSecurityContext(), "getUserId")
                        : null);
        if (legacyPrincipalId != null) {
            log.warn("[swarm-provision] Using deprecated userId/user_id as principal_id fallback; caller should send principal_id");
            return legacyPrincipalId;
        }
        String servicePrincipalId = Environment.getInstance().get("EA_EVENT_MANAGER_SERVICE_PRINCIPAL_ID", "");
        if (servicePrincipalId != null && !servicePrincipalId.isBlank()) {
            log.warn("[swarm-provision] Using EA_EVENT_MANAGER_SERVICE_PRINCIPAL_ID as principal_id fallback for internal swarm start");
            return servicePrincipalId.trim();
        }
        return null;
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

    private String extractString(JsonObject result, String key) {
        if (result == null) return null;
        if (result.has(key) && !result.get(key).isJsonNull()) return result.get(key).getAsString();
        if (result.has("data") && result.get("data").isJsonObject()) {
            return extractString(result.getAsJsonObject("data"), key);
        }
        return null;
    }

    private JsonObject engineExecute(String serviceType, JsonObject params) throws Exception {
        var call = new ServiceCall(engine);
        call.setType(serviceType);
        call.setParams(params);
        call.setSource(ServiceCallSource.INTERNAL);
        call.putMetadata(InternalCallMetadata.PERCH_LIFECYCLE_CALL, true);
        call.putMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        ServiceCallResponse response = engine.execute(call);
        if (response.getBody() == null || response.getBody().isJsonNull()) {
            return new JsonObject();
        }
        if (response.getBody().isJsonObject()) {
            return response.getBody().getAsJsonObject();
        }
        JsonObject wrapped = new JsonObject();
        wrapped.add("data", response.getBody());
        return wrapped;
    }

    private static String safe(String s) { return s != null ? s : "unknown"; }

    static String pipelineRuntimeKey(String pipelineMetadataId) {
        if (pipelineMetadataId == null || pipelineMetadataId.isBlank()
                || !pipelineMetadataId.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("Unsafe pipeline metadata id");
        }
        return pipelineMetadataId;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private static String optString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return null;
        return obj.get(key).getAsString();
    }

    private static JsonObject ok(String message) {
        JsonObject r = new JsonObject();
        r.addProperty("success", true);
        r.addProperty("message", message);
        return r;
    }

    private static JsonObject error(String message) {
        JsonObject r = new JsonObject();
        r.addProperty("success", false);
        r.addProperty("error", message);
        return r;
    }

    private PerchHelper perchHelper() {
        return new PerchHelper();
    }

    private String metadataValue(ServiceCall call, String key) {
        if (call == null || call.getMetadata(key) == null) {
            return null;
        }
        String value = call.getMetadata(key).toString();
        return value.isBlank() ? null : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
