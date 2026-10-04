package com.everyarrow.eventengine.plugins.console.domain.logs;

import com.everyarrow.dittoe.utility.Utils;
import com.everyarrow.eventengine.plugins.console.domain.enums.SocketEvents;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hybrid monitor that combines EFS file reading (for historical logs) with real-time 
 * TCP socket streaming (via SocketAppender).
 * 
 * Flow:
 * 1. On user subscription: Read and send all existing logs from EFS file (one-time)
 * 2. Register as listener for real-time log events from TCP socket
 * 3. Stream new logs as they arrive via SocketAppender
 * 
 * This replaces LogFileMonitor completely - no file watching/polling is performed.
 */
public class HybridLogMonitor implements AutoCloseable, LogEventListener {
    private static final Logger logger = LoggerFactory.getLogger(HybridLogMonitor.class);
    private static final int MAX_CHUNK_SIZE = 32 * 1024; // 32KB
    
    private final Path logFilePath;
    private final String roomId;
    private final String pipelineMetadataId;
    private final String pipelineExecutionId;
    private final RealtimeGateway gateway;
    private final LogEventDispatcher dispatcher;
    private final Set<String> watchingUserIds;
    
    private boolean registered;
    
    /**
     * Creates a new hybrid log monitor.
     *
     * @param logFilePath         the path to the EFS log file (for historical logs)
     * @param roomId              the Socket.IO room ID for broadcasting
     * @param orchestrationId     the orchestration ID
     * @param groupExecutionId    the group execution ID
     * @param pipelineMetadataId  the pipeline metadata ID
     * @param pipelineExecutionId the pipeline execution ID
     * @param realtimeGateway     the shared realtime gateway for broadcasting
     * @param dispatcher          the log event dispatcher for real-time events
     */
    public HybridLogMonitor(Path logFilePath, String roomId, 
                           String orchestrationId, String groupExecutionId,
                           String pipelineMetadataId, String pipelineExecutionId,
                           RealtimeGateway gateway, LogEventDispatcher dispatcher) {
        this.logFilePath = logFilePath;
        this.roomId = roomId;
        this.pipelineMetadataId = pipelineMetadataId;
        this.pipelineExecutionId = pipelineExecutionId;
        this.gateway = gateway;
        this.dispatcher = dispatcher;
        this.watchingUserIds = ConcurrentHashMap.newKeySet();
        this.registered = false;
    }
    
    /**
     * Adds a user to this monitor. Sends all existing logs from EFS (one-time read)
     * and registers for real-time streaming via TCP socket.
     *
     * @param userId the user ID
     * @param socket the user's socket connection
     */
    public synchronized void addUser(String userId, RealtimeConnection socket) {
        logger.info("Adding user {} to hybrid monitor for pipeline: {}", userId, pipelineExecutionId);
        
        watchingUserIds.add(userId);
        
        // Step 1: Send all existing logs from EFS (one-time read, no watching)
        sendExistingLogsFromEFS(socket);
        
        // Step 2: Join room for broadcasts
        socket.joinRoom(roomId);
        
        // Step 3: Register for real-time SocketAppender events (first user only)
        if (!registered) {
            dispatcher.registerListener(pipelineExecutionId, this);
            registered = true;
            logger.info("Registered for real-time log events for pipeline: {}", pipelineExecutionId);
        }
    }
    
    /**
     * Removes a user from this monitor. Unregisters from real-time events if no users remain.
     *
     * @param userId the user ID to remove
     */
    public synchronized void removeUser(String userId) {
        logger.info("Removing user {} from hybrid monitor for pipeline: {}", userId, pipelineExecutionId);
        watchingUserIds.remove(userId);
        
        // Unregister if no users left
        if (watchingUserIds.isEmpty() && registered) {
            dispatcher.unregisterListener(pipelineExecutionId, this);
            registered = false;
            logger.info("Unregistered from real-time log events for pipeline: {}", pipelineExecutionId);
        }
    }
    
    /**
     * Checks if this monitor has any active users.
     *
     * @return true if there are users watching, false otherwise
     */
    public boolean hasUsers() {
        return !watchingUserIds.isEmpty();
    }
    
    /**
     * Gets the room ID for this monitor.
     *
     * @return the room ID
     */
    public String getRoomId() {
        return roomId;
    }
    
    /**
     * Sends all existing logs from EFS file to a specific socket.
     * This is a one-time read operation - no file watching is performed.
     */
    private void sendExistingLogsFromEFS(RealtimeConnection socket) {
        try {
            if (logFilePath == null) {
                sendLogsToSocket(socket, List.of("No historical logs available yet..."));
                return;
            }

            if (!Files.exists(logFilePath)) {
                logger.warn("EFS log file does not exist: {}", logFilePath.toAbsolutePath());
                sendLogsToSocket(socket, List.of("No historical logs available yet..."));
                return;
            }
            
            logger.info("Reading existing logs from EFS: {}", logFilePath.toAbsolutePath());
            List<String> allLines = Files.readAllLines(logFilePath, StandardCharsets.UTF_8);
            
            if (allLines.isEmpty()) {
                sendLogsToSocket(socket, List.of("No logs available yet..."));
            } else {
                sendLogsToSocket(socket, allLines);
                logger.info("Sent {} historical log lines from EFS to user", allLines.size());
            }
            
        } catch (IOException e) {
            logger.error("Error reading existing logs from EFS: {}", logFilePath, e);
            sendLogsToSocket(socket, List.of("Error reading historical logs: " + e.getMessage()));
        }
    }
    
    /**
     * Called when a new log event arrives via TCP SocketAppender.
     * Broadcasts the log to all users in the room.
     * This is the real-time streaming path.
     */
    @Override
    public void onLogEvent(String orchestrationId, String groupExecutionId,
                          String pipelineMetadataId, String pipelineExecutionId,
                          String logMessage) {
        if (!this.pipelineExecutionId.equals(pipelineExecutionId)) {
            return; // Not for this monitor
        }
        
        // Broadcast the log line to all users in the room
        broadcastLogsToRoom(List.of(logMessage));
        logger.trace("Broadcast real-time log to room {} for pipeline {}", roomId, pipelineExecutionId);
    }
    
    /**
     * Broadcasts logs to all users in the room via WebSocket.
     */
    private void broadcastLogsToRoom(List<String> logs) {
        List<List<String>> chunks = chunkLogs(logs, MAX_CHUNK_SIZE);
        for (List<String> chunk : chunks) {
            JsonObject payload = new JsonObject();
            payload.addProperty("pipelineMetadataId", pipelineMetadataId);
            payload.addProperty("pipelineExecutionId", pipelineExecutionId);
            payload.add("logs", Utils.getGson().toJsonTree(chunk, 
                new TypeToken<List<String>>(){}.getType()).getAsJsonArray());
            
            gateway.broadcast(roomId, SocketEvents.on_logs_received.eventName(),
                               payload.toString());
        }
    }
    
    /**
     * Sends logs to a specific socket (used for historical logs).
     */
    private void sendLogsToSocket(RealtimeConnection socket, List<String> logs) {
        List<List<String>> chunks = chunkLogs(logs, MAX_CHUNK_SIZE);
        for (List<String> chunk : chunks) {
            JsonObject payload = new JsonObject();
            payload.addProperty("roomId", roomId);
            payload.addProperty("pipelineMetadataId", pipelineMetadataId);
            payload.addProperty("pipelineExecutionId", pipelineExecutionId);
            payload.add("logs", Utils.getGson().toJsonTree(chunk, 
                new TypeToken<List<String>>(){}.getType()).getAsJsonArray());
            
            socket.send(SocketEvents.fetch_pipeline_logs.eventName(), payload.toString());
        }
    }
    
    /**
     * Splits logs into chunks to avoid exceeding message size limits.
     */
    private List<List<String>> chunkLogs(List<String> logs, int maxChunkSize) {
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
     * Closes the monitor and unregisters from real-time events.
     */
    @Override
    public void close() {
        logger.info("Closing hybrid monitor for pipeline: {}", pipelineExecutionId);
        if (registered) {
            dispatcher.unregisterListener(pipelineExecutionId, this);
            registered = false;
        }
    }
}
