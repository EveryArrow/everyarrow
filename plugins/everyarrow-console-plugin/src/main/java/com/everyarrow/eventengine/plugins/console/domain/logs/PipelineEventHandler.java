package com.everyarrow.eventengine.plugins.console.domain.logs;

import com.everyarrow.dittoe.utility.Utils;
import com.everyarrow.eventengine.plugins.console.domain.enums.SocketEvents;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * PipelineEventHandler handles events related to pipeline logs streaming from EFS.
 * It manages user subscriptions to log streams and broadcasts status updates.
 */
public class PipelineEventHandler {
    private static final Logger logger = LoggerFactory.getLogger(PipelineEventHandler.class);
    // Maximum chunk size in bytes (32KB)
    private static final int MAX_CHUNK_SIZE = 32 * 1024;

    private final LogStreamingService streamingService;
    private final RealtimeGateway gateway;

    /**
     * Constructs a PipelineEventHandler.
     *
     * @param streamingService the LogStreamingService for managing log streams.
     * @param gateway the engine realtime gateway for broadcasting events.
     */
    public PipelineEventHandler(LogStreamingService streamingService, RealtimeGateway gateway) {
        this.streamingService = streamingService;
        this.gateway = gateway;
    }

    /**
     * Splits the given list of log lines into chunks so that the UTF-8 byte size of each chunk does not exceed maxChunkSize.
     *
     * @param logs         the list of log lines.
     * @param maxChunkSize the maximum chunk size in bytes.
     * @return a list of log chunks.
     */
    public static List<List<String>> chunkLogs(List<String> logs, int maxChunkSize) {
        List<List<String>> chunks = new ArrayList<>();
        List<String> currentChunk = new ArrayList<>();
        int currentSize = 0;
        for (String log : logs) {
            int logSize = log.getBytes(StandardCharsets.UTF_8).length;
            int overhead = 1; // account for newline/comma
            if (currentSize + logSize + overhead > maxChunkSize && !currentChunk.isEmpty()) {
                chunks.add(new ArrayList<>(currentChunk));
                currentChunk.clear();
                currentSize = 0;
            }
            currentChunk.add(log);
            currentSize += logSize + overhead;
        }
        if (!currentChunk.isEmpty()) {
            chunks.add(currentChunk);
        }
        return chunks;
    }

    /**
     * Handles a request to start/stop pipeline log streaming from EFS.
     *
     * @param socket             the socket that sent the event.
     * @param pipelineIdentifier a JSON string containing "orchestrationId", "groupExecutionId", "pipelineId", and "toggle".
     */
    public void handleStartPipelineLogs(RealtimeConnection socket, String pipelineIdentifier) {
        logger.info("Handling {} event: {}", SocketEvents.fetch_pipeline_logs.eventName(), pipelineIdentifier);
        try {
            JsonObject json = JsonParser.parseString(pipelineIdentifier).getAsJsonObject();
            String orchestrationId = json.get("orchestrationId").getAsString();
            String groupExecutionId = json.get("groupExecutionId").getAsString();
            String pipelineId = json.get("pipelineId").getAsString();
            String pipelineExecutionId = json.get("pipelineExecutionId").getAsString();
            boolean toggle = json.get("toggle").getAsBoolean();
            
            // Extract auth params from the request (assuming they're included)
            JsonObject authParams = new JsonObject();
            if (json.has("_api_key")) {
                authParams.add("_api_key", json.get("_api_key"));
            }
            if (json.has("auth_provider_id")) {
                authParams.add("auth_provider_id", json.get("auth_provider_id"));
            }

            String userId = socket.getId(); // Use socket ID as user ID

            if (!toggle) {
                logger.info("Received request to stop pipeline logs for user: {}", userId);
                streamingService.unsubscribeFromLogs(userId, socket, orchestrationId, groupExecutionId, pipelineId, pipelineExecutionId);
                return;
            }

            // Subscribe to logs - this will send existing logs and start monitoring
            streamingService.subscribeToLogs(userId, socket, orchestrationId, groupExecutionId, pipelineId, pipelineExecutionId);
            logger.info("User {} subscribed to pipeline logs", userId);
            
        } catch (Exception e) {
            logger.error("Error processing {} event: {}", SocketEvents.fetch_pipeline_logs.eventName(), e.getMessage(), e);
            socket.send(SocketEvents.fetch_pipeline_logs.eventName(), "{\"error\": \"Error retrieving logs: " + e.getMessage() + "\"}");
        }
    }

    /**
     * Handles a request to toggle monitoring pipeline status.
     *
     * @param socket             the socket that sent the event.
     * @param pipelineIdentifier the pipeline identifier.
     */
    public void handleMonitorPipelineGroupStatus(RealtimeConnection socket, String pipelineIdentifier) {
        System.out.println("Handling " + SocketEvents.monitor_pipeline_group_status.eventName() + " event: " + pipelineIdentifier);
        try {
            JsonObject json = JsonParser.parseString(pipelineIdentifier).getAsJsonObject();
            String pipelineGroupExecutionId = json.get("pipelineGroupExecutionId").getAsString();
            boolean toggle = json.get("toggle").getAsBoolean();

            if (toggle) {
                streamingService.authorizePipelineGroupStatusRoom(socket, pipelineGroupExecutionId);
                socket.joinRoom(pipelineGroupExecutionId);
                System.out.println("Starting monitoring for " + pipelineGroupExecutionId + " for " + socket.getId());
            } else {
                socket.leaveRoom(pipelineGroupExecutionId);
                System.out.println("Stopping monitoring for " + pipelineGroupExecutionId + " for " + socket.getId());
            }
        } catch (Exception e) {
            System.out.println("Error processing " + SocketEvents.fetch_pipeline_logs.eventName() + " event: " + e.getMessage());
            socket.send(SocketEvents.fetch_pipeline_logs.eventName(), "Error retrieving logs");
        }
    }

    /**
     * Emits a pipeline status update event to clients.
     * Broadcasts to a room keyed by pipelineExecutionId.
     *
     * @param pipelineGroupExecutionId the pipeline group execution identifier.
     * @param pipelineMetadataId       the pipeline metadata identifier.
     * @param pipelineExecutionId      the pipeline execution identifier.
     * @param status                   the updated status
     */
    public void emitPipelineStatusUpdate(String pipelineGroupExecutionId, String pipelineMetadataId, String pipelineExecutionId, String status) {
        JsonObject payload = new JsonObject();
        payload.addProperty("pipelineGroupExecutionId", pipelineGroupExecutionId);
        payload.addProperty("pipelineMetadataId", pipelineMetadataId);
        payload.addProperty("pipelineExecutionId", pipelineExecutionId);
        payload.addProperty("pipelineStatus", status);

        gateway.broadcast(pipelineExecutionId, SocketEvents.on_pipeline_status_update.eventName(), payload.toString());
        gateway.broadcast(pipelineGroupExecutionId, SocketEvents.on_pipeline_status_update.eventName(), payload.toString());
    }


    public void emitPipelineGroupStatusUpdate(String groupExecutionId, String pipelineStatus) {
        JsonObject payload = new JsonObject();
        payload.addProperty("pipelineGroupExecutionId", groupExecutionId);
        payload.addProperty("pipelineGroupStatus", pipelineStatus);
        gateway.broadcast(groupExecutionId, SocketEvents.on_pipeline_group_status_update.eventName(), payload.toString());
    }

    /**
     * Emits an error count update event to clients.
     * Broadcasts to a room keyed by pipelineExecutionId.
     *
     * @param pipelineMetadataId  the pipeline metadata identifier.
     * @param pipelineExecutionId the pipeline execution identifier.
     * @param errorCount          the current error count.
     */
    public void emitErrorCountUpdate(String pipelineMetadataId, String pipelineExecutionId, int errorCount) {
        JsonObject payload = new JsonObject();
        payload.addProperty("pipelineMetadataId", pipelineMetadataId);
        payload.addProperty("pipelineExecutionId", pipelineExecutionId);
        payload.addProperty("errorCount", errorCount);

        gateway.broadcast(pipelineExecutionId, SocketEvents.on_error_count_update.eventName(), payload.toString());
    }

    public void unsubscribeConnection(String connectionId) {
        streamingService.unsubscribeUserFromAll(connectionId);
    }
}
