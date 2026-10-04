package com.everyarrow.eventengine.plugins.console.domain.logs;

import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages all active hybrid log monitors. Provides a centralized service for subscribing/unsubscribing
 * users to pipeline log streams. Handles monitor lifecycle (creation and cleanup).
 * 
 * Uses HybridLogMonitor which combines EFS file reading (historical) with TCP socket streaming (real-time).
 */
public class LogStreamingService {
    private static final Logger logger = LoggerFactory.getLogger(LogStreamingService.class);
    
    private final ConcurrentHashMap<String, HybridLogMonitor> activeMonitors;
    private final LogFilePathResolver pathResolver;
    private final RealtimeGateway gateway;
    private final LogEventDispatcher dispatcher;
    
    /**
     * Creates a new log streaming service.
     * 
     * @param gateway  the Event Manager realtime gateway
     * @param dispatcher the log event dispatcher for real-time TCP log events
     */
    public LogStreamingService(RealtimeGateway gateway, LogEventDispatcher dispatcher) {
        this.activeMonitors = new ConcurrentHashMap<>();
        this.pathResolver = new LogFilePathResolver();
        this.gateway = gateway;
        this.dispatcher = dispatcher;
    }
    
    /**
     * Subscribes a user to log streaming for a specific pipeline execution.
     * Creates a new monitor if one doesn't exist, or adds the user to an existing monitor.
     * 
     * @param userId the user ID
     * @param socket the user's socket connection
     * @param orchestrationId the orchestration (group) ID
     * @param groupExecutionId the group execution ID
     * @param pipelineId the pipeline metadata ID
     * @throws LogFilePathResolver.LogFilePathResolutionException if path cannot be resolved
     */
    public void subscribeToLogs(String userId, RealtimeConnection socket, String orchestrationId,
                                String groupExecutionId, String pipelineId, String pipelineExecutionId)
            throws Exception {
        
        logger.info("Subscribing user {} to logs for orchestration={}, groupExecution={}, pipeline={}", 
            userId, orchestrationId, groupExecutionId, pipelineId);
        
        pathResolver.authorizePipelineLogRoom(orchestrationId, groupExecutionId, pipelineId, pipelineExecutionId, socket);

        // Resolve the log file path. Create room ID for this specific pipeline execution.
        String roomId = createRoomId(orchestrationId, groupExecutionId, pipelineId, pipelineExecutionId);
        Path resolvedLogFilePath = null;
        try {
            resolvedLogFilePath = pathResolver.resolveLogFilePath(orchestrationId, groupExecutionId, pipelineId, pipelineExecutionId, socket);
        } catch (LogFilePathResolver.LogFilePathResolutionException e) {
            logger.warn("Log file path is not ready yet for pipelineExecutionId={}; subscribing for real-time logs only",
                    pipelineExecutionId, e);
        }
        final Path logFilePath = resolvedLogFilePath;
        
        // Get or create hybrid monitor
        HybridLogMonitor monitor = activeMonitors.computeIfAbsent(roomId, key -> {
            logger.info("Creating new hybrid monitor for file: {}", logFilePath);
            return new HybridLogMonitor(logFilePath, roomId, orchestrationId, groupExecutionId,
                                       pipelineId, pipelineExecutionId, gateway, dispatcher);
        });
        
        // Add user to the monitor
        monitor.addUser(userId, socket);
        
        logger.info("User {} subscribed to logs. Active monitors: {}", userId, activeMonitors.size());
    }

    public void authorizePipelineGroupStatusRoom(
            RealtimeConnection socket,
            String pipelineGroupExecutionId) throws Exception {
        pathResolver.authorizePipelineGroupStatusRoom(pipelineGroupExecutionId, socket);
    }
    
    /**
     * Unsubscribes a user from log streaming.
     * Removes the user from the monitor and cleans up the monitor if no users remain.
     * 
     * @param userId the user ID
     * @param orchestrationId the orchestration (group) ID
     * @param groupExecutionId the group execution ID
     * @param pipelineId the pipeline metadata ID
     */
    public void unsubscribeFromLogs(String userId, RealtimeConnection socket, String orchestrationId, String groupExecutionId,
                                    String pipelineId, String pipelineExecutionId) {
        logger.info("Unsubscribing user {} from logs for orchestration={}, groupExecution={}, pipeline={}", 
            userId, orchestrationId, groupExecutionId, pipelineId);

        String roomId = createRoomId(orchestrationId, groupExecutionId, pipelineId, pipelineExecutionId);
        HybridLogMonitor monitor = activeMonitors.get(roomId);
        if (monitor == null) {
            logger.warn("No monitor found for room: {}", roomId);
            return;
        }

        monitor.removeUser(userId);

        if (!monitor.hasUsers()) {
            logger.info("No users left in monitor for room: {}. Cleaning up.", roomId);
            cleanupMonitor(roomId, monitor);
        }

        logger.info("User {} unsubscribed from logs. Active monitors: {}", userId, activeMonitors.size());
    }
    
    /**
     * Unsubscribes a user from all log streams (e.g., on disconnect).
     * 
     * @param userId the user ID
     */
    public void unsubscribeUserFromAll(String userId) {
        logger.info("Unsubscribing user {} from all log streams", userId);
        
        activeMonitors.forEach((filePathKey, monitor) -> {
            monitor.removeUser(userId);
            if (!monitor.hasUsers()) {
                logger.info("No users left in monitor for file: {}. Cleaning up.", filePathKey);
                cleanupMonitor(filePathKey, monitor);
            }
        });
    }
    
    /**
     * Cleans up a monitor by closing it and removing it from the active monitors map.
     */
    private void cleanupMonitor(String filePathKey, HybridLogMonitor monitor) {
        try {
            monitor.close();
            activeMonitors.remove(filePathKey);
            logger.info("Monitor cleaned up for file: {}. Remaining monitors: {}", filePathKey, activeMonitors.size());
        } catch (Exception e) {
            logger.error("Error cleaning up monitor for file: {}", filePathKey, e);
        }
    }
    
    /**
     * Creates a unique room ID for a pipeline execution.
     */
    private String createRoomId(String orchestrationId, String groupExecutionId, String pipelineId,
                                String pipelineExecutionId) {
        return String.format("logs_%s_%s_%s_%s", orchestrationId, groupExecutionId, pipelineId, pipelineExecutionId);
    }
    
    /**
     * Gets the number of active monitors (for monitoring/debugging).
     */
    public int getActiveMonitorCount() {
        return activeMonitors.size();
    }
    
    /**
     * Shuts down all monitors and cleans up resources.
     */
    public void shutdown() {
        logger.info("Shutting down log streaming service. Active monitors: {}", activeMonitors.size());
        activeMonitors.forEach((key, monitor) -> {
            try {
                monitor.close();
            } catch (Exception e) {
                logger.error("Error closing monitor for file: {}", key, e);
            }
        });
        activeMonitors.clear();
        logger.info("Log streaming service shutdown complete");
    }
}
