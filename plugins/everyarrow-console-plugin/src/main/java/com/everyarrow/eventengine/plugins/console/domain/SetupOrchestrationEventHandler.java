package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.plugins.console.domain.enums.SocketEvents;
import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Customer-scoped setup orchestration subscriptions with bounded late-result
 * replay.
 */
public final class SetupOrchestrationEventHandler {

    static final int MAX_COMPLETED_REQUESTS = 1_000;
    static final Duration COMPLETION_TTL = Duration.ofMinutes(15);

    private static final Logger logger =
            LoggerFactory.getLogger(SetupOrchestrationEventHandler.class);

    private final RealtimeGateway gateway;
    private final ConcurrentHashMap<String, RequestOwner> requestOwners =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletedRequest> completedRequests =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ProgressUpdate> latestUpdates =
            new ConcurrentHashMap<>();

    public SetupOrchestrationEventHandler(RealtimeGateway gateway) {
        if (gateway == null) {
            throw new IllegalArgumentException("RealtimeGateway is required");
        }
        this.gateway = gateway;
    }

    public void registerRequest(String requestId, String customerId) {
        requireId(requestId, "requestId");
        requireId(customerId, "customerId");
        cleanupExpired();
        requestOwners.put(requestId, new RequestOwner(customerId, Instant.now()));
    }

    public void handleMonitorSetupOrchestration(
            RealtimeConnection connection,
            String requestId) {
        requireId(requestId, "requestId");
        AuthenticationHandler.SocketAuthData authData =
                AuthenticationHandler.getAuthData(connection.getId());
        if (authData == null
                || authData.getCustomerId() == null
                || authData.getCustomerId().isBlank()) {
            throw new SecurityAccessDeniedException(
                    "Authenticated customer scope is required for setup monitoring");
        }

        RequestOwner owner = requestOwners.get(requestId);
        if (owner == null || !owner.customerId().equals(authData.getCustomerId())) {
            throw new SecurityAccessDeniedException(
                    "Setup request is not visible to the authenticated customer");
        }

        String room = roomName(owner.customerId(), requestId);
        connection.joinRoom(room);
        CompletedRequest cached = completedRequests.get(requestId);
        if (cached != null && !cached.isExpired()) {
            connection.send(SocketEvents.on_setup_orchestration_update.eventName(), cached.payload());
            return;
        }
        ProgressUpdate latest = latestUpdates.get(requestId);
        if (latest != null && !latest.isExpired()) {
            connection.send(SocketEvents.on_setup_orchestration_update.eventName(), latest.payload());
        }
    }

    public void emitSetupOrchestrationUpdate(
            String requestId,
            String stepMessage,
            int currentStep,
            int totalSteps) {
        RequestOwner owner = requireOwner(requestId);
        JsonObject update = new JsonObject();
        update.addProperty("requestId", requestId);
        update.addProperty("message", stepMessage);
        update.addProperty("currentStep", currentStep);
        update.addProperty("totalSteps", totalSteps);
        update.addProperty("timestamp", Instant.now().toString());
        String payload = update.toString();
        latestUpdates.put(requestId, new ProgressUpdate(payload, Instant.now()));
        enforceLatestUpdateBound();
        gateway.broadcast(
                roomName(owner.customerId(), requestId),
                SocketEvents.on_setup_orchestration_update.eventName(),
                payload);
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
        RequestOwner owner = requireOwner(requestId);
        JsonObject completion = new JsonObject();
        completion.addProperty("requestId", requestId);
        completion.addProperty("completed", true);
        completion.addProperty("success", success);
        completion.addProperty("message", message);
        if (pipelineMetadataGroupId != null) {
            completion.addProperty("pipelineMetadataGroupId", pipelineMetadataGroupId);
        }
        if (errorCode != null && !errorCode.isBlank()) {
            completion.addProperty("errorCode", errorCode);
        }
        completion.addProperty("timestamp", Instant.now().toString());

        cleanupExpired();
        completedRequests.put(
                requestId,
                new CompletedRequest(owner.customerId(), completion.toString(), Instant.now()));
        latestUpdates.remove(requestId);
        enforceCacheBound();

        String room = roomName(owner.customerId(), requestId);
        gateway.broadcast(
                room,
                SocketEvents.on_setup_orchestration_update.eventName(),
                completion.toString());
        gateway.connectionsInRoom(room).forEach(connection -> connection.leaveRoom(room));
    }

    int completedRequestCount() {
        cleanupExpired();
        return completedRequests.size();
    }

    int latestUpdateCount() {
        cleanupExpired();
        return latestUpdates.size();
    }

    private RequestOwner requireOwner(String requestId) {
        requireId(requestId, "requestId");
        RequestOwner owner = requestOwners.get(requestId);
        if (owner == null) {
            throw new IllegalStateException("Setup request owner was not registered");
        }
        return owner;
    }

    private void cleanupExpired() {
        completedRequests.entrySet().removeIf(entry -> entry.getValue().isExpired());
        latestUpdates.entrySet().removeIf(entry -> entry.getValue().isExpired());
        Instant ownerCutoff = Instant.now().minus(COMPLETION_TTL);
        requestOwners.entrySet().removeIf(entry ->
                entry.getValue().registeredAt().isBefore(ownerCutoff)
                        && !completedRequests.containsKey(entry.getKey()));
    }

    private void enforceCacheBound() {
        int overflow = completedRequests.size() - MAX_COMPLETED_REQUESTS;
        if (overflow <= 0) {
            return;
        }
        completedRequests.entrySet().stream()
                .sorted(Comparator.comparing(entry -> entry.getValue().completedAt()))
                .limit(overflow)
                .map(java.util.Map.Entry::getKey)
                .toList()
                .forEach(completedRequests::remove);
    }

    private void enforceLatestUpdateBound() {
        int overflow = latestUpdates.size() - MAX_COMPLETED_REQUESTS;
        if (overflow <= 0) {
            return;
        }
        latestUpdates.entrySet().stream()
                .sorted(Comparator.comparing(entry -> entry.getValue().updatedAt()))
                .limit(overflow)
                .map(java.util.Map.Entry::getKey)
                .toList()
                .forEach(latestUpdates::remove);
    }

    private static String roomName(String customerId, String requestId) {
        return "setup:" + customerId + ":" + requestId;
    }

    private static void requireId(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }

    private record RequestOwner(String customerId, Instant registeredAt) {
    }

    private record CompletedRequest(
            String customerId,
            String payload,
            Instant completedAt) {

        private boolean isExpired() {
            return completedAt.isBefore(Instant.now().minus(COMPLETION_TTL));
        }
    }

    private record ProgressUpdate(String payload, Instant updatedAt) {

        private boolean isExpired() {
            return updatedAt.isBefore(Instant.now().minus(COMPLETION_TTL));
        }
    }
}
