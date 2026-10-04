package com.everyarrow.eventengine.plugins.console.domain.logs;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * TCP server that receives log events from runner instances via Log4j SocketAppender.
 * Listens on a configurable port, accepts connections from runners, and parses incoming
 * JSON-formatted log events line-by-line, dispatching them to the LogEventDispatcher.
 * 
 * Each runner connection is handled in a separate thread from a cached thread pool.
 */
public class LogSocketServer implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(LogSocketServer.class);
    private static final int DEFAULT_PORT = 4560;
    private static final int SHUTDOWN_TIMEOUT_SECONDS = 10;
    
    private final int port;
    private final LogEventDispatcher dispatcher;
    private final ExecutorService executorService;
    private final AtomicBoolean running;
    private final AtomicInteger activeConnections;
    
    private ServerSocket serverSocket;
    private Thread acceptThread;
    
    /**
     * Creates a LogSocketServer with the default port.
     *
     * @param dispatcher the dispatcher to send parsed log events to
     */
    public LogSocketServer(LogEventDispatcher dispatcher) {
        this(DEFAULT_PORT, dispatcher);
    }
    
    /**
     * Creates a LogSocketServer with a custom port.
     *
     * @param port       the port to listen on
     * @param dispatcher the dispatcher to send parsed log events to
     */
    public LogSocketServer(int port, LogEventDispatcher dispatcher) {
        this.port = port;
        this.dispatcher = dispatcher;
        this.executorService = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r);
            t.setName("LogSocketServer-Client-" + t.threadId());
            t.setDaemon(true);
            return t;
        });
        this.running = new AtomicBoolean(false);
        this.activeConnections = new AtomicInteger(0);
    }
    
    /**
     * Starts the socket server and begins accepting connections.
     * This method returns immediately after starting the accept thread.
     *
     * @throws IOException if the server socket cannot be created
     */
    public void start() throws IOException {
        if (running.get()) {
            logger.warn("LogSocketServer already running on port {}", port);
            return;
        }
        
        serverSocket = new ServerSocket(port);
        running.set(true);
        
        acceptThread = new Thread(this::acceptConnections, "LogSocketServer-Accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        
        logger.info("LogSocketServer started on port {} and ready to accept connections", port);
    }
    
    /**
     * Main accept loop - continuously accepts incoming connections from runners.
     * Each accepted connection is handled in a separate thread.
     */
    private void acceptConnections() {
         logger.info("Accept thread started, waiting for runner connections...");
        
        while (running.get()) {
            try {
                Socket clientSocket = serverSocket.accept();
                int connCount = activeConnections.incrementAndGet();
                logger.info("Accepted log connection from {} (active connections: {})", 
                           clientSocket.getRemoteSocketAddress(), connCount);
                
                // Handle each client connection in a separate thread
                executorService.submit(() -> handleClient(clientSocket));
                
            } catch (SocketException e) {
                if (running.get()) {
                    logger.error("Socket exception in accept loop", e);
                } else {
                    logger.debug("Socket closed during shutdown");
                }
            } catch (IOException e) {
                if (running.get()) {
                    logger.error("Error accepting connection", e);
                }
            }
        }
        
        logger.info("Accept thread stopped");
    }
    
    /**
     * Handles a single client connection - reads JSON log events line-by-line and dispatches them.
     * Continues reading until the connection is closed or an error occurs.
     *
     * @param clientSocket the connected client socket
     */
    private void handleClient(Socket clientSocket) {
        String remoteAddress = clientSocket.getRemoteSocketAddress().toString();
        logger.info("Starting log event handler for connection from {}", remoteAddress);
        
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(clientSocket.getInputStream(), StandardCharsets.UTF_8))) {
            
            String line;
            int eventCount = 0;
            
            while ((line = reader.readLine()) != null && running.get()) {
                try {
                    // Parse JSON log event
                    JsonObject logEvent = JsonParser.parseString(line).getAsJsonObject();
                    
                    // Extract metadata from MDC context
                    String pipelineMetadataId = getStringOrNull(logEvent, "pipelineMetadataId");
                    String pipelineExecutionId = getStringOrNull(logEvent, "pipelineExecutionId");
                    String groupExecutionId = getStringOrNull(logEvent, "groupExecutionId");
                    String orchestrationId = getStringOrNull(logEvent, "orchestrationId");
                    
                    // Extract the actual log message
                    String message = getStringOrNull(logEvent, "message");
                    
                    // DEBUG: Print received log event
                    System.out.println("=== LOG EVENT RECEIVED ===");
                    System.out.println("Raw JSON: " + line);
                    System.out.println("Parsed:");
                    System.out.println("  pipelineMetadataId: " + pipelineMetadataId);
                    System.out.println("  pipelineExecutionId: " + pipelineExecutionId);
                    System.out.println("  groupExecutionId: " + groupExecutionId);
                    System.out.println("  orchestrationId: " + orchestrationId);
                    System.out.println("  message: " + message);
                    System.out.println("========================");
                    
                    if (pipelineExecutionId == null || message == null) {
                        logger.warn("Received log event missing required fields from {}: {}", 
                                   remoteAddress, line);
                        continue;
                    }
                    
                    // Dispatch to registered listeners
                    dispatcher.dispatchLogEvent(orchestrationId, groupExecutionId, 
                                               pipelineMetadataId, pipelineExecutionId, message);
                    
                    eventCount++;
                    if (eventCount % 100 == 0) {
                        logger.debug("Processed {} log events from {}", eventCount, remoteAddress);
                    }
                    
                } catch (Exception e) {
                    logger.error("Error parsing log event from {}: {}", remoteAddress, line, e);
                }
            }
            
            logger.info("Connection from {} closed after processing {} log events", 
                       remoteAddress, eventCount);
            
        } catch (IOException e) {
            logger.error("Error reading from client socket {}", remoteAddress, e);
        } finally {
            try {
                clientSocket.close();
            } catch (IOException e) {
                logger.error("Error closing client socket {}", remoteAddress, e);
            }
            
            int connCount = activeConnections.decrementAndGet();
            logger.info("Connection from {} cleaned up (active connections: {})", 
                       remoteAddress, connCount);
        }
    }
    
    /**
     * Helper method to safely extract a string value from JSON, returning null if not present.
     */
    private String getStringOrNull(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() 
               ? json.get(key).getAsString() 
               : null;
    }
    
    /**
     * Gets the number of currently active connections.
     *
     * @return the number of active runner connections
     */
    public int getActiveConnectionCount() {
        return activeConnections.get();
    }
    
    /**
     * Gets the port this server is listening on.
     *
     * @return the server port
     */
    public int getPort() {
        return port;
    }
    
    /**
     * Checks if the server is currently running.
     *
     * @return true if running, false otherwise
     */
    public boolean isRunning() {
        return running.get();
    }
    
    /**
     * Stops the server and cleans up all resources.
     * Closes the server socket, interrupts the accept thread, and shuts down the executor service.
     */
    @Override
    public void close() {
        logger.info("Shutting down LogSocketServer on port {}", port);
        running.set(false);
        
        // Close server socket to stop accepting new connections
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
                logger.info("Server socket closed");
            }
        } catch (IOException e) {
            logger.error("Error closing server socket", e);
        }
        
        // Shutdown executor service
        executorService.shutdown();
        try {
            if (!executorService.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                logger.warn("Executor service did not terminate in {} seconds, forcing shutdown", 
                           SHUTDOWN_TIMEOUT_SECONDS);
                executorService.shutdownNow();
            } else {
                logger.info("Executor service terminated gracefully");
            }
        } catch (InterruptedException e) {
            logger.warn("Interrupted while waiting for executor service termination");
            executorService.shutdownNow();
            Thread.currentThread().interrupt();
        }
        
        // Interrupt accept thread
        if (acceptThread != null && acceptThread.isAlive()) {
            acceptThread.interrupt();
            try {
                acceptThread.join(2000);
            } catch (InterruptedException e) {
                logger.warn("Interrupted while waiting for accept thread to stop");
                Thread.currentThread().interrupt();
            }
        }
        
        logger.info("LogSocketServer shutdown complete. Final active connections: {}", 
                   activeConnections.get());
    }
}
