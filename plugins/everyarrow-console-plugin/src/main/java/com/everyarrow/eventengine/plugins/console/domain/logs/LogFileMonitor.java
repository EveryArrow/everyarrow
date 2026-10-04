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
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Monitors a single log file for changes and broadcasts updates to subscribed users via WebSocket.
 * Manages the lifecycle of watching a log file, including reading existing content and tailing new content.
 */
public class LogFileMonitor implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(LogFileMonitor.class);
    private static final int MAX_CHUNK_SIZE = 32 * 1024; // 32KB
    
    private final Path logFilePath;
    private final String roomId;
    private final String pipelineMetadataId;
    private final String pipelineExecutionId;
    private final RealtimeGateway gateway;
    private final Set<String> watchingUserIds;
    private final ExecutorService watcherThread;
    private final AtomicBoolean running;
    
    private WatchService watchService;
    private RandomAccessFile reader;
    private long pointer;
    
    /**
     * Creates a new log file monitor.
     * 
     * @param logFilePath the path to the log file to monitor
     * @param roomId the Socket.IO room ID for broadcasting
     * @param pipelineMetadataId the pipeline metadata ID
     * @param pipelineExecutionId the pipeline execution ID
     * @param realtimeGateway the shared realtime gateway for broadcasting
     */
    public LogFileMonitor(
            Path logFilePath,
            String roomId,
            String pipelineMetadataId,
            String pipelineExecutionId,
            RealtimeGateway gateway) {
        this.logFilePath = logFilePath;
        this.roomId = roomId;
        this.pipelineMetadataId = pipelineMetadataId;
        this.pipelineExecutionId = pipelineExecutionId;
        this.gateway = gateway;
        this.watchingUserIds = ConcurrentHashMap.newKeySet();
        this.watcherThread = Executors.newSingleThreadExecutor();
        this.running = new AtomicBoolean(false);
        this.pointer = 0;
    }
    
    /**
     * Adds a user to this monitor. Sends all existing logs to the user's socket and joins the room.
     * Starts monitoring if this is the first user.
     * 
     * @param userId the user ID
     * @param socket the user's socket connection
     */
    public synchronized void addUser(String userId, RealtimeConnection socket) {
        logger.info("Adding user {} to monitor for file: {}", userId, logFilePath);
        
        // Add user to tracking set
        watchingUserIds.add(userId);
        
        // Send all existing logs to this user
        sendExistingLogs(socket);
        
        // Join the room for future broadcasts
        socket.joinRoom(roomId);
        
        // Start monitoring if this is the first user
        if (watchingUserIds.size() == 1 && !running.get()) {
            startMonitoring();
        }
    }
    
    /**
     * Removes a user from this monitor. Stops monitoring if this was the last user.
     * 
     * @param userId the user ID to remove
     */
    public synchronized void removeUser(String userId) {
        logger.info("Removing user {} from monitor for file: {}", userId, logFilePath);
        watchingUserIds.remove(userId);
        
        // Stop monitoring if no users left
        if (watchingUserIds.isEmpty()) {
            stopMonitoring();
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
     */
    public String getRoomId() {
        return roomId;
    }
    
    /**
     * Sends all existing logs in the file to a specific socket.
     */
    private void sendExistingLogs(RealtimeConnection socket) {
        try {
            logger.info("Checking if log file exists: {}", logFilePath.toAbsolutePath());
            logger.info("File exists check result: {}", Files.exists(logFilePath));
            
            if (!Files.exists(logFilePath)) {
                logger.warn("Log file does not exist: {}", logFilePath.toAbsolutePath());
                sendLogsToSocket(socket, List.of("No logs found..."));
                return;
            }
            
            logger.info("Reading existing logs from: {}", logFilePath.toAbsolutePath());
            List<String> allLines = Files.readAllLines(logFilePath, StandardCharsets.UTF_8);
            
            if (allLines.isEmpty()) {
                sendLogsToSocket(socket, List.of("No logs available yet..."));
            } else {
                sendLogsToSocket(socket, allLines);
            }
            
            logger.info("Sent {} existing log lines to user", allLines.size());
            
            // Open the RandomAccessFile and set pointer to current end of file
            // so future tailing starts from here
            if (reader == null) {
                reader = new RandomAccessFile(logFilePath.toFile(), "r");
            }
            pointer = reader.length();
            
        } catch (IOException e) {
            logger.error("Error reading existing logs from {}", logFilePath, e);
            sendLogsToSocket(socket, List.of("Error reading logs: " + e.getMessage()));
        }
    }
    
    /**
     * Starts monitoring the log file for changes.
     */
    private void startMonitoring() {
        if (running.get()) {
            logger.warn("Monitor already running for file: {}", logFilePath);
            return;
        }
        
        running.set(true);
        watcherThread.submit(this::monitorFileChanges);
        logger.info("Started monitoring file: {}", logFilePath);
    }
    
    /**
     * Stops monitoring the log file.
     */
    private void stopMonitoring() {
        running.set(false);
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException e) {
                logger.error("Error closing watch service", e);
            }
        }
        if (reader != null) {
            try {
                reader.close();
            } catch (IOException e) {
                logger.error("Error closing log file reader", e);
            }
        }
        logger.info("Stopped monitoring file: {}", logFilePath);
    }
    
    /**
     * Main monitoring loop that watches for file changes.
     */
    private void monitorFileChanges() {
        try {
            // Create watch service for the parent directory
            watchService = FileSystems.getDefault().newWatchService();
            Path parentDir = logFilePath.getParent();
            
            if (parentDir == null) {
                logger.error("Cannot get parent directory for: {}", logFilePath);
                return;
            }

            parentDir.register(watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY);
            logger.info("Registered watch service on directory: {}", parentDir);
            
            while (running.get()) {
                WatchKey key;
                try {
                    // Wait for events with 1 second timeout
                    key = watchService.poll(1, java.util.concurrent.TimeUnit.SECONDS);
                    if (key == null) {
                        continue;
                    }
                } catch (InterruptedException e) {
                    logger.info("Watch service interrupted");
                    Thread.currentThread().interrupt();
                    break;
                }
                
                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();
                    
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        continue;
                    }
                    
                    @SuppressWarnings("unchecked")
                    WatchEvent<Path> ev = (WatchEvent<Path>) event;
                    Path filename = ev.context();
                    Path changedFile = parentDir.resolve(filename);

                    // Check if the changed file is our log file
                    if (changedFile.equals(logFilePath)) {
                        if (kind == StandardWatchEventKinds.ENTRY_CREATE) {
                            logger.debug("Log file created: {}", logFilePath);
                            // Reset pointer and (re)open reader when file is created
                            pointer = 0;
                            if (reader != null) {
                                try {
                                    reader.close();
                                } catch (IOException e) {
                                    logger.error("Error closing existing log file reader", e);
                                }
                            }
                            try {
                                reader = new RandomAccessFile(logFilePath.toFile(), "r");
                                // Read and broadcast any initial content in the newly created file
                                readAndBroadcastNewContent();
                            } catch (IOException e) {
                                logger.error("Error opening log file after creation: {}", logFilePath, e);
                            }
                        }

                        if (kind == StandardWatchEventKinds.ENTRY_MODIFY) {
                            logger.debug("Detected change in log file: {}", logFilePath);
                            readAndBroadcastNewContent();
                        }
                    }
                }
                
                boolean valid = key.reset();
                if (!valid) {
                    logger.warn("Watch key no longer valid");
                    break;
                }
            }
            
        } catch (IOException e) {
            logger.error("Error setting up file monitoring for {}", logFilePath, e);
        } finally {
            running.set(false);
        }
    }
    
    /**
     * Reads new content from the file and broadcasts it to all users in the room.
     */
    private void readAndBroadcastNewContent() {
        try {
            if (!Files.exists(logFilePath)) {
                return;
            }

            if (reader == null) {
                reader = new RandomAccessFile(logFilePath.toFile(), "r");
                pointer = 0;
            }

            long len = reader.length();

            // Handle truncation/rotation: if file shrank, restart from beginning
            if (len < pointer) {
                pointer = 0;
            }

            if (len <= pointer) {
                // No new content
                return;
            }

            // Read only the new content
            List<String> newLines = new ArrayList<>();
            reader.seek(pointer);
            String line;
            while ((line = reader.readLine()) != null) {
                newLines.add(line);
            }

            if (!newLines.isEmpty()) {
                pointer = reader.getFilePointer();
                broadcastLogsToRoom(newLines);
                logger.debug("Broadcast {} new log lines to room {}", newLines.size(), roomId);
            }

        } catch (IOException e) {
            logger.error("Error reading new content from {}", logFilePath, e);
        }
    }
    
    /**
     * Broadcasts logs to all users in the room.
     */
    private void broadcastLogsToRoom(List<String> logs) {
        List<List<String>> chunks = chunkLogs(logs, MAX_CHUNK_SIZE);
        for (List<String> chunk : chunks) {
            JsonObject payload = new JsonObject();
            payload.addProperty("pipelineMetadataId", pipelineMetadataId);
            payload.addProperty("pipelineExecutionId", pipelineExecutionId);
            payload.add("logs", Utils.getGson().toJsonTree(chunk, new TypeToken<List<String>>(){}.getType()).getAsJsonArray());
            
            gateway.broadcast(roomId, SocketEvents.on_logs_received.eventName(), payload.toString());
        }
    }
    
    /**
     * Sends logs to a specific socket.
     */
    private void sendLogsToSocket(RealtimeConnection socket, List<String> logs) {
        List<List<String>> chunks = chunkLogs(logs, MAX_CHUNK_SIZE);
        for (List<String> chunk : chunks) {
            JsonObject payload = new JsonObject();
            payload.addProperty("roomId", roomId);
            payload.addProperty("pipelineMetadataId", pipelineMetadataId);
            payload.addProperty("pipelineExecutionId", pipelineExecutionId);
            payload.add("logs", Utils.getGson().toJsonTree(chunk, new TypeToken<List<String>>(){}.getType()).getAsJsonArray());
            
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
    
    @Override
    public void close() {
        logger.info("Closing monitor for file: {}", logFilePath);
        stopMonitoring();
        watcherThread.shutdown();
        try {
            if (!watcherThread.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
                watcherThread.shutdownNow();
            }
        } catch (InterruptedException e) {
            watcherThread.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
