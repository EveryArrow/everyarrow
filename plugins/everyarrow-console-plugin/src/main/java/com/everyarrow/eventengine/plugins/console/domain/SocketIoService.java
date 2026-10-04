package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.plugins.console.domain.enums.SocketEvents;
import com.everyarrow.eventengine.plugins.console.domain.logs.LogStreamingService;
import com.everyarrow.eventengine.plugins.console.domain.logs.PipelineEventHandler;
import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Console realtime facade. Event Manager owns transport authentication and
 * lifecycle; this class owns console-specific subscriptions and broadcasts.
 */
public final class SocketIoService {

    private static final Logger logger = LoggerFactory.getLogger(SocketIoService.class);

    private final AuthenticationHandler authHandler = new AuthenticationHandler();
    private final PipelineEventHandler pipelineEventHandler;
    private final SetupOrchestrationEventHandler setupOrchestrationEventHandler;

    public SocketIoService(RealtimeGateway gateway, LogStreamingService streamingService) {
        this.pipelineEventHandler = new PipelineEventHandler(streamingService, gateway);
        this.setupOrchestrationEventHandler = new SetupOrchestrationEventHandler(gateway);
    }

    public void handleConnection(RealtimeConnection connection) {
        if (!authHandler.resolveIdentity(connection)) {
            connection.send(
                    SocketEvents.authentication.eventName(),
                    "{\"status\":\"error\",\"message\":\"Customer identity could not be resolved\"}");
            connection.disconnect();
            return;
        }

        connection.on(
                SocketEvents.fetch_pipeline_logs.eventName(),
                args -> pipelineEventHandler.handleStartPipelineLogs(connection, stringArgument(args)));
        connection.on(
                SocketEvents.monitor_pipeline_group_status.eventName(),
                args -> pipelineEventHandler.handleMonitorPipelineGroupStatus(connection, stringArgument(args)));
        connection.on(
                SocketEvents.monitor_setup_orchestration.eventName(),
                args -> setupOrchestrationEventHandler.handleMonitorSetupOrchestration(
                        connection, stringArgument(args)));
        connection.onDisconnect(() -> handleDisconnect(connection));
        logger.info("Console realtime handlers attached to connection {}", connection.getId());
    }

    public void handleDisconnect(RealtimeConnection connection) {
        authHandler.removeAuthData(connection);
        pipelineEventHandler.unsubscribeConnection(connection.getId());
    }

    public void emitPipelineStatusUpdate(
            String pipelineGroupExecutionId,
            String pipelineMetadataId,
            String pipelineExecutionId,
            String status) {
        pipelineEventHandler.emitPipelineStatusUpdate(
                pipelineGroupExecutionId, pipelineMetadataId, pipelineExecutionId, status);
    }

    public void emitPipelineGroupStatusUpdate(String groupExecutionId, String pipelineGroupStatus) {
        pipelineEventHandler.emitPipelineGroupStatusUpdate(groupExecutionId, pipelineGroupStatus);
    }

    public void emitErrorCountUpdate(
            String pipelineMetadataId,
            String pipelineExecutionId,
            int errorCount) {
        pipelineEventHandler.emitErrorCountUpdate(
                pipelineMetadataId, pipelineExecutionId, errorCount);
    }

    public void registerSetupRequest(String requestId, String customerId) {
        setupOrchestrationEventHandler.registerRequest(requestId, customerId);
    }

    public void emitSetupOrchestrationUpdate(
            String requestId,
            String stepMessage,
            int currentStep,
            int totalSteps) {
        setupOrchestrationEventHandler.emitSetupOrchestrationUpdate(
                requestId, stepMessage, currentStep, totalSteps);
    }

    public void emitSetupOrchestrationComplete(
            String requestId,
            boolean success,
            String message,
            String pipelineMetadataGroupId) {
        emitSetupOrchestrationComplete(requestId, success, message, pipelineMetadataGroupId, null);
    }

    public void emitSetupOrchestrationComplete(
            String requestId,
            boolean success,
            String message,
            String pipelineMetadataGroupId,
            String errorCode) {
        setupOrchestrationEventHandler.emitSetupOrchestrationComplete(
                requestId, success, message, pipelineMetadataGroupId, errorCode);
    }

    public AuthenticationHandler.SocketAuthData getSocketAuthData(RealtimeConnection connection) {
        return authHandler.getAuthData(connection);
    }

    private static String stringArgument(Object[] args) {
        if (args == null || args.length == 0 || args[0] == null) {
            throw new IllegalArgumentException("Realtime event payload is required");
        }
        return args[0] instanceof String text ? text : args[0].toString();
    }
}
