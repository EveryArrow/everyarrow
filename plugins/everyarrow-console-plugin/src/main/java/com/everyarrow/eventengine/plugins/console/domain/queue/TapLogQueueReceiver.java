package com.everyarrow.eventengine.plugins.console.domain.queue;

import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.eventengine.plugins.console.domain.enums.QueueMessageType;
import com.everyarrow.eventengine.plugins.console.domain.logs.LogsEventManager;
import com.everyarrow.eventengine.plugins.console.domain.logs.PipelineExecutionKey;
import com.everyarrow.eventengine.plugins.console.domain.messaging.DurableTopicSubscriber;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;
import jakarta.jms.TextMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Listens to pipeline status events on a JMS topic and dispatches them via {@link LogsEventManager}.
 * Handles pipeline status updates, group status updates, and error count updates.
 * Does NOT handle pipeline logs - those are streamed from EFS directly.
 */
public final class TapLogQueueReceiver implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(TapLogQueueReceiver.class);
    private static final String DEFAULT_TOPIC_NAME = "pipeline-topic";
    private static final String DEFAULT_SUBSCRIPTION_NAME = "everyarrow-console-status";
    private static final String DEFAULT_CLIENT_ID = "everyarrow-console";

    private final LogsEventManager eventManager;
    private final DurableTopicSubscriber subscriber;

    public TapLogQueueReceiver(LogsEventManager eventManager) {
        this.eventManager = eventManager;
        Environment environment = Environment.getInstance();

        subscriber = new DurableTopicSubscriber(
            defaultIfBlank(environment.get("JMS_TOPIC_NAME"), DEFAULT_TOPIC_NAME),
            defaultIfBlank(environment.get("JMS_SUBSCRIPTION_NAME"), DEFAULT_SUBSCRIPTION_NAME),
            defaultIfBlank(environment.get("JMS_CLIENT_ID"), DEFAULT_CLIENT_ID),
                new StatusMessageListener());
    }

    /**
     * Starts the durable subscriber.
     */
    public void start() {
        try {
            subscriber.start();
        } catch (Exception e) {
            log.error("Unable to start TapLogQueueReceiver: {}", e.getMessage(), e);
        }
    }

    @Override
    public void close() {
        subscriber.close();
    }

    private String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    /**
     * Message processing logic for pipeline status events only.
     */
    private class StatusMessageListener implements MessageListener {
        @Override
        public void onMessage(Message message) {
            if (!(message instanceof TextMessage txt)) {
                log.warn("Ignoring non‑text message: {}", message);
                return;
            }

            try {
                JsonObject json = JsonParser.parseString(txt.getText()).getAsJsonObject();
                processStatusMessage(json);

            } catch (Exception ex) {
                log.error("Failed to process status message: {}", ex.getMessage(), ex);
            }
        }
    }

    void processStatusMessage(JsonObject json) {
        QueueStatusMessage statusMessage = normalizeStatusMessage(json);
        QueueMessageType type = statusMessage.type();
        JsonObject payload = statusMessage.payload();

        switch (type) {
            case update_pipeline_status -> {
                String status = payload.get("pipelineStatus").getAsString();

                PipelineExecutionKey key = new PipelineExecutionKey(
                        payload.get("pipelineGroupExecutionId").getAsString(),
                        payload.get("pipelineMetadataId").getAsString(),
                        payload.get("pipelineExecutionId").getAsString());

                System.out.printf("Received %s message for key %s. Status: %s%n", type, key, status);
                log.debug("Received {} message for key {}. Status: {}", type, key, status);
                eventManager.firePipelineStatusUpdate(key, status);
            }
            case update_pipeline_group_status -> {
                String groupExecutionId = payload.get("pipelineGroupExecutionId").getAsString();
                String pipelineStatus = payload.get("pipelineGroupStatus").getAsString();

                System.out.printf("Received %s message for groupExecutionId %s. Status: %s%n", type, groupExecutionId, pipelineStatus);
                log.debug("Received {} message for groupExecutionId {}. Status: {}", type, groupExecutionId, pipelineStatus);
                eventManager.firePipelineGroupStatusUpdate(groupExecutionId, pipelineStatus);
            }
            case pipeline_error_count -> {
                int errorCount = payload.get("errorCount").getAsInt();

                PipelineExecutionKey key = new PipelineExecutionKey(
                        payload.get("pipelineGroupExecutionId").getAsString(),
                        payload.get("pipelineMetadataId").getAsString(),
                        payload.get("pipelineExecutionId").getAsString());

                System.out.printf("Received %s message for key %s. Error count: %d%n", type, key, errorCount);
                log.debug("Received {} message for key {}. Error count: {}", type, key, errorCount);
                eventManager.fireErrorCountUpdate(key, errorCount);
            }
            case pipeline_logs -> log.debug("Skipping pipeline_logs message - handled by LogStreamingService");
        }
    }

    private QueueStatusMessage normalizeStatusMessage(JsonObject json) {
        if (json.has("messageType")) {
            return new QueueStatusMessage(
                    QueueMessageType.valueOf(json.get("messageType").getAsString()),
                    json.getAsJsonObject("payload"));
        }

        String serviceType = json.get("serviceType").getAsString();
        JsonObject params = json.getAsJsonObject("params");
        return switch (serviceType) {
            case "pipeline.status" -> new QueueStatusMessage(
                    QueueMessageType.update_pipeline_status,
                    normalizePipelineStatusPayload(params));
            case "pipeline.error_count" -> new QueueStatusMessage(
                    QueueMessageType.pipeline_error_count,
                    params);
            case "pipeline.log" -> new QueueStatusMessage(
                    QueueMessageType.pipeline_logs,
                    params);
            default -> throw new IllegalArgumentException("Unsupported runner topic serviceType: " + serviceType);
        };
    }

    private JsonObject normalizePipelineStatusPayload(JsonObject params) {
        String pipelineMetadataId = params.get("pipelineMetadataId").getAsString();
        JsonObject payload = new JsonObject();
        payload.addProperty("pipelineMetadataId", pipelineMetadataId);
        payload.addProperty("pipelineStatus", params.get("pipelineStatus").getAsString());

        JsonObject instrumentation = params.getAsJsonObject("instrumentation");
        payload.addProperty("pipelineGroupExecutionId",
                firstString(params, "pipelineGroupExecutionId", instrumentation, "pipelineGroupExecutionId"));
        payload.addProperty("pipelineExecutionId", pipelineExecutionId(params, pipelineMetadataId));
        return payload;
    }

    private String pipelineExecutionId(JsonObject params, String pipelineMetadataId) {
        if (params.has("pipelineExecutionId")) {
            return params.get("pipelineExecutionId").getAsString();
        }

        JsonObject instrumentation = params.getAsJsonObject("instrumentation");
        for (var element : instrumentation.getAsJsonArray("pipelines")) {
            JsonObject pipeline = element.getAsJsonObject();
            if (pipelineMetadataId.equals(pipeline.get("metadataId").getAsString())) {
                return pipeline.get("executionId").getAsString();
            }
        }
        throw new IllegalArgumentException("Missing pipeline execution id for " + pipelineMetadataId);
    }

    private String firstString(JsonObject first, String firstKey, JsonObject second, String secondKey) {
        if (first.has(firstKey) && !first.get(firstKey).isJsonNull()) {
            return first.get(firstKey).getAsString();
        }
        return second.get(secondKey).getAsString();
    }

    private record QueueStatusMessage(QueueMessageType type, JsonObject payload) {
    }
}
