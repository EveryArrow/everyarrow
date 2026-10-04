package com.everyarrow.dittoe.swarm.runner.manager.queue;

import com.everyarrow.dittoe.swarm.runner.DittoeRunner;
import com.everyarrow.dittoe.swarm.runner.handler.RunPipelineHandler;
import com.everyarrow.dittoe.swarm.runner.instrumentation.Instrumentation;
import com.everyarrow.dittoe.swarm.runner.instrumentation.Pipeline;
import com.everyarrow.dittoe.swarm.runner.config.ProviderType;
import com.everyarrow.dittoe.swarm.runner.utils.ConfigUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.regions.internal.util.EC2MetadataUtils;

import java.time.Instant;
import java.util.List;

/**
 * Abstract QueueManager provides common message building and handling logic for
 * messaging.
 * All message construction (heartbeat, pipeline completion, instance messages,
 * and log messages)
 * is centralized here so that concrete implementations can simply call these
 * helpers via super.
 */
public abstract class QueueManager {
    private static final Logger logger = LoggerFactory.getLogger(QueueManager.class);
    private static final String SWARM_COMMAND_DISPATCH = "swarm.command.dispatch";
    private static final String PIPELINE_STATUS = "pipeline.status";
    private static final String PIPELINE_HEARTBEAT = "pipeline.heartbeat";
    private static final String RUNNER_STATUS_ACTION = "runner_status";

    /**
     * Constructs a JSON object representing the status message of a pipeline
     * process.
     * This message includes metadata about the pipeline such as its group ID,
     * individual ID,
     * and the current status of the pipeline operation.
     *
     * @param pipelineMetadataGroupId The group ID associated with the pipeline
     *                                metadata.
     *                                This ID groups related pipeline processes
     *                                together.
     * @param pipelineMetadataId      The unique identifier for the pipeline
     *                                metadata.
     *                                This ID is specific to the pipeline instance
     *                                being reported.
     * @param instrumentation         Instrumentation details for the pipeline.
     * @param shortLivedInstances     Whether the pipelines are to be run on
     *                                short-lived instances.
     * @param pipelineStatus          The current status of the pipeline operation,
     *                                typically "SUCCESSFUL" or "FAILED".
     * @param message                 An optional message string.
     * @return JsonObject representing the structured message to be sent to the
     *         queue.
     */
    /**
     * Helper to wrap data in a QueueEnvelope.
     */
    protected JsonObject wrapInEnvelope(String serviceType, JsonObject params) {
        JsonObject env = new JsonObject();
        env.addProperty("serviceType", serviceType);
        env.add("params", params);
        return env;
    }

    protected String getRunnerInstanceId() {
        if (getInstanceProvider() == ProviderType.DOCKER) {
            return ConfigUtils.getConfig().getRunnerId();
        }
        return EC2MetadataUtils.getInstanceId();
    }

    protected ProviderType getInstanceProvider() {
        return ConfigUtils.getConfig().getProviderType();
    }

    protected JsonObject buildPipelineCompletedMessage(String pipelineMetadataGroupId,
            String pipelineMetadataId,
            Instrumentation instrumentation,
            boolean shortLivedInstances,
            String pipelineStatus,
            String message) {
        logger.debug("Entering buildPipelineCompletedMessage(groupId={}, metadataId={}, status={}, shortLived={})",
                pipelineMetadataGroupId, pipelineMetadataId, pipelineStatus, shortLivedInstances);

        JsonObject params = new JsonObject();
        params.addProperty("action", RUNNER_STATUS_ACTION);
        // Legacy compatibility: include messageType inside params if needed, or just
        // rely on serviceType
        params.addProperty("legacyMessageType", MessageType.pipeline_completed.name());

        params.addProperty("pipelineMetadataGroupId", pipelineMetadataGroupId);
        params.addProperty("pipelineMetadataId", pipelineMetadataId);
        params.addProperty("groupExecutionId", instrumentation.getGroupExecutionId());
        for (Pipeline pipeline : instrumentation.getPipelineInstrumentations()) {
            if (pipelineMetadataId.equals(pipeline.getMetadataId())) {
                params.addProperty("pipelineExecutionId", pipeline.getExecutionId());
                break;
            }
        }
        params.addProperty("projectId", instrumentation.getProjectId());
        params.addProperty("pipelineStatus", pipelineStatus);
        params.addProperty("shortLivedInstances", shortLivedInstances);
        params.addProperty("instanceProvider", getInstanceProvider().name());
        params.addProperty("instanceId", resolveRunnerInstanceId());
        if (message != null) {
            params.addProperty("message", message);
        }

        JsonObject instrumentationObject = new JsonObject();
        instrumentationObject.addProperty("customerId", instrumentation.getCustomerId());
        instrumentationObject.addProperty("principalId", instrumentation.getUserId());
        instrumentationObject.addProperty("userId", instrumentation.getUserId());
        instrumentationObject.addProperty("pipelineGroupInstrumentationId",
                instrumentation.getGroupInstrumentationId());
        instrumentationObject.addProperty("pipelineGroupExecutionId", instrumentation.getGroupExecutionId());

        JsonArray pipelines = new JsonArray();
        for (Pipeline pipelineInstrumentation : instrumentation.getPipelineInstrumentations()) {
            JsonObject pipeline = new JsonObject();
            pipeline.addProperty("metadataId", pipelineInstrumentation.getMetadataId());
            pipeline.addProperty("instrumentationId", pipelineInstrumentation.getInstrumentationId());
            pipeline.addProperty("executionId", pipelineInstrumentation.getExecutionId());

            JsonArray tasks = new JsonArray();
            pipelineInstrumentation.getTasks().forEach((taskName, taskInfo) -> {
                JsonObject task = new JsonObject();
                task.addProperty("name", taskName);
                task.addProperty("instrumentationId", taskInfo.getInstrumentationId());
                task.addProperty("executionId", taskInfo.getExecutionId());
                tasks.add(task);
            });
            pipeline.add("tasks", tasks);
            pipelines.add(pipeline);
        }
        instrumentationObject.add("pipelines", pipelines);
        params.add("instrumentation", instrumentationObject);

        return wrapInEnvelope(PIPELINE_STATUS, params);
    }

    private String resolveRunnerInstanceId() {
        try {
            String instanceId = getRunnerInstanceId();
            return instanceId == null || instanceId.isBlank() ? "unknown" : instanceId;
        } catch (RuntimeException ex) {
            logger.debug("Unable to resolve EC2 instance id for status message", ex);
            return "unknown";
        }
    }

    protected JsonObject buildHeartbeatMessage(String pipelineMetadataGroupId,
            String pipelineMetadataId, String groupExecutionId,
            String pipelineExecutionId, String instanceId) {
        JsonObject params = new JsonObject();
        params.addProperty("action", RUNNER_STATUS_ACTION);
        params.addProperty("pipelineMetadataGroupId", pipelineMetadataGroupId);
        params.addProperty("pipelineMetadataId", pipelineMetadataId);
        params.addProperty("groupExecutionId", groupExecutionId);
        params.addProperty("pipelineExecutionId", pipelineExecutionId);
        params.addProperty("instanceId", instanceId);

        return wrapInEnvelope(PIPELINE_HEARTBEAT, params);
    }

    protected JsonObject buildLogMessage(String pipelineGroupExecutionId,
            String pipelineMetadataId,
            String pipelineExecutionId,
            List<String> logLines) {
        JsonObject params = new JsonObject();
        params.addProperty("pipelineGroupExecutionId", pipelineGroupExecutionId);
        params.addProperty("pipelineMetadataId", pipelineMetadataId);
        params.addProperty("pipelineExecutionId", pipelineExecutionId);

        JsonArray logsArray = new JsonArray();
        for (String log : logLines) {
            logsArray.add(log);
        }
        params.add("logs", logsArray);
        params.addProperty("timestamp", Instant.now().toString());

        return wrapInEnvelope("pipeline.log", params);
    }

    protected JsonObject buildErrorCountMessage(String pipelineGroupExecutionId,
            String pipelineMetadataId,
            String pipelineExecutionId,
            int errorCount) {
        JsonObject params = new JsonObject();
        params.addProperty("pipelineGroupExecutionId", pipelineGroupExecutionId);
        params.addProperty("pipelineMetadataId", pipelineMetadataId);
        params.addProperty("pipelineExecutionId", pipelineExecutionId);
        params.addProperty("timestamp", Instant.now().toString());
        params.addProperty("errorCount", errorCount);

        return wrapInEnvelope("pipeline.error_count", params);
    }

    protected boolean handleMessage(JsonObject jsonObject) {
        if (jsonObject == null || !jsonObject.has("serviceType")
                || !jsonObject.get("serviceType").isJsonPrimitive()) {
            return false;
        }
        String type = jsonObject.get("serviceType").getAsString();
        logger.debug("Entering handleMessage() with serviceType={}", type);

        boolean result = false;
        if ("pipeline.execute".equals(type)) {
            if (!jsonObject.has("params") || !jsonObject.get("params").isJsonObject()) {
                return false;
            }
            JsonObject params = jsonObject.get("params").getAsJsonObject();
            logger.debug("Dispatching to RunPipelineHandler.handle");
            result = RunPipelineHandler.handle(params);
        } else if ("instance.suspend".equals(type)) {
            logger.info("Received suspend command; requesting lifecycle-aware drain");
            DittoeRunner.requestShutdown("instance.suspend command");
            result = true;
        } else {
            logger.debug("ServiceType {} is not handled; ignoring", type);
        }
        return result;
    }

    protected JsonObject resolveMessage(String messageBody) {
        logger.debug("Entering resolveMessage() for runner command payload");
        try {
            JsonObject jsonObject = JsonParser.parseString(messageBody).getAsJsonObject();
            // Validate QueueEnvelope format
            if (jsonObject.has("serviceType") && jsonObject.has("params")) {
                logger.debug("resolveMessage() successfully validated QueueEnvelope");
                return jsonObject;
            } else {
                logger.debug("resolveMessage() missing 'serviceType' or 'params'");
            }
        } catch (Exception e) {
            logger.error("Failed to resolve message: {}", messageBody, e);
        }
        return null;
    }

    protected JsonObject buildInstanceMessage(MessageType messageType,
            String provider,
            String ec2InstanceId) {
        JsonObject params = new JsonObject();
        params.addProperty("instanceProvider", provider);
        params.addProperty("instanceId", ec2InstanceId);
        params.addProperty("legacyMessageType", messageType.name());

        return wrapInEnvelope("instance.status", params);
    }

    public abstract void sendPipelineCompletedMessage(String pipelineMetadataGroupId,
            String pipelineMetadataId,
            Instrumentation instrumentation,
            boolean shortLivedInstances,
            String pipelineStatus,
            String message);

    public abstract void sendInstanceMessage(MessageType messageType);

    public void sendPipelineCompletedMessage(String groupId, String pipelineId, Instrumentation instrumentation,
            boolean shortLived, String status, String message, boolean cleanupConfirmed) {
        sendPipelineCompletedMessage(groupId, pipelineId, instrumentation, shortLived, status, message);
    }

    public abstract void listen();

    /**
     * Stops message delivery without closing producers needed by active work.
     */
    public abstract void stopAccepting();

    public abstract void sendLogMessage(String pipelineGroupExecutionId,
            String pipelineMetadataId,
            String pipelineExecutionId,
            List<String> logLines);

    public abstract void sendErrorCountMessage(String pipelineGroupExecutionId,
            String pipelineMetadataId,
            String pipelineExecutionId,
            int errorCount);

    public abstract void sendHeartbeat(String pipelineMetadataGroupId,
            String pipelineMetadataId, String groupExecutionId,
            String pipelineExecutionId, String instanceId);

    /**
     * Shuts down the queue manager and releases all resources.
     */
    public abstract void shutdown();
}
