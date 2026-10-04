package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.plugins.console.domain.logs.LogEventDispatcher;
import com.everyarrow.eventengine.plugins.console.domain.logs.LogSocketServer;
import com.everyarrow.eventengine.plugins.console.domain.logs.LogStreamingService;
import com.everyarrow.eventengine.plugins.console.domain.logs.LogsEventManager;
import com.everyarrow.eventengine.plugins.console.domain.queue.TapLogQueueReceiver;
import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.function.Consumer;

/**
 * Owns console log and status services while Event Manager owns the shared
 * realtime transport.
 */
public final class ConsoleRealtimeRuntime implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(ConsoleRealtimeRuntime.class);

    private final RealtimeGateway gateway;
    private final LogEventDispatcher logEventDispatcher;
    private final LogStreamingService logStreamingService;
    private final SocketIoService socketIoService;
    private final Consumer<RealtimeConnection> connectionListener;
    private LogSocketServer logSocketServer;
    private TapLogQueueReceiver logQueueReceiver;
    private boolean listenerAttached;
    private boolean started;

    public ConsoleRealtimeRuntime(RealtimeGateway gateway) {
        if (gateway == null) {
            throw new IllegalArgumentException("RealtimeGateway is required");
        }
        this.gateway = gateway;
        this.logEventDispatcher = new LogEventDispatcher();
        this.logStreamingService = new LogStreamingService(gateway, logEventDispatcher);
        this.socketIoService = new SocketIoService(gateway, logStreamingService);
        this.connectionListener = socketIoService::handleConnection;
    }

    public synchronized void attach() {
        if (listenerAttached) {
            return;
        }
        gateway.addConnectionListener(connectionListener);
        listenerAttached = true;
    }

    public synchronized void start() {
        if (started) {
            return;
        }
        attach();
        startLogSocketServer();

        logQueueReceiver = new TapLogQueueReceiver(createLogsEventManager());
        logQueueReceiver.start();
        started = true;
        logger.info("Console realtime services initialized");
    }

    public SocketIoService getSocketIoService() {
        return socketIoService;
    }

    public LogEventDispatcher getLogEventDispatcher() {
        return logEventDispatcher;
    }

    @Override
    public synchronized void close() {
        if (listenerAttached) {
            gateway.removeConnectionListener(connectionListener);
            listenerAttached = false;
        }
        if (logQueueReceiver != null) {
            logQueueReceiver.close();
            logQueueReceiver = null;
        }
        logStreamingService.shutdown();
        if (logSocketServer != null) {
            logSocketServer.close();
            logSocketServer = null;
        }
        started = false;
    }

    private void startLogSocketServer() {
        int logPort = Integer.parseInt(
                System.getenv().getOrDefault("CONSOLE_SERVICE_LOG_PORT", "4560"));
        try {
            logSocketServer = new LogSocketServer(logPort, logEventDispatcher);
            logSocketServer.start();
            logger.info("LogSocketServer started on port {}", logPort);
        } catch (IOException error) {
            logger.error("LogSocketServer could not start; runner log streaming is unavailable", error);
        }
    }

    private LogsEventManager createLogsEventManager() {
        LogsEventManager eventManager = new LogsEventManager();
        eventManager.addPipelineStatusUpdateListener((key, status) ->
                socketIoService.emitPipelineStatusUpdate(
                        key.pipelineGroupExecutionId(),
                        key.pipelineMetadataId(),
                        key.pipelineExecutionId(),
                        status));
        eventManager.addPipelineGroupStatusUpdateListener(
                socketIoService::emitPipelineGroupStatusUpdate);
        eventManager.addErrorCountUpdateListener((key, errorCount) ->
                socketIoService.emitErrorCountUpdate(
                        key.pipelineMetadataId(),
                        key.pipelineExecutionId(),
                        errorCount));
        return eventManager;
    }
}
