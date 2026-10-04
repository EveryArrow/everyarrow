package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupOrchestrationEventHandlerTest {

    @Test
    void broadcastsOnlyToCustomerScopedRequestRoom() {
        CapturingGateway gateway = new CapturingGateway();
        SetupOrchestrationEventHandler handler = new SetupOrchestrationEventHandler(gateway);
        handler.registerRequest("request-1", "customer-1");

        handler.emitSetupOrchestrationUpdate("request-1", "Working", 1, 3);

        assertEquals("setup:customer-1:request-1", gateway.lastRoom);
        assertEquals("setup:orchestration:update", gateway.lastEvent);
        assertTrue(gateway.lastPayload.contains("\"requestId\":\"request-1\""));
    }

    @Test
    void rejectsUpdatesForUnregisteredRequests() {
        SetupOrchestrationEventHandler handler =
                new SetupOrchestrationEventHandler(new CapturingGateway());

        assertThrows(
                IllegalStateException.class,
                () -> handler.emitSetupOrchestrationUpdate("unknown", "Working", 1, 3));
    }

    @Test
    void retainsOnlyTheLatestProgressUntilCompletion() {
        SetupOrchestrationEventHandler handler =
                new SetupOrchestrationEventHandler(new CapturingGateway());
        handler.registerRequest("request-1", "customer-1");

        handler.emitSetupOrchestrationUpdate("request-1", "First", 1, 3);
        handler.emitSetupOrchestrationUpdate("request-1", "Second", 2, 3);

        assertEquals(1, handler.latestUpdateCount());

        handler.emitSetupOrchestrationComplete("request-1", true, "Done", "group-1");

        assertEquals(0, handler.latestUpdateCount());
        assertEquals(1, handler.completedRequestCount());
    }

    @Test
    void preservesStableDomainErrorCodeInAsyncCompletion() {
        CapturingGateway gateway = new CapturingGateway();
        SetupOrchestrationEventHandler handler = new SetupOrchestrationEventHandler(gateway);
        handler.registerRequest("request-1", "customer-1");

        handler.emitSetupOrchestrationComplete(
                "request-1", false, "Discovery changed", null, "DISCOVERY_DRIFT");

        assertTrue(gateway.lastPayload.contains("\"errorCode\":\"DISCOVERY_DRIFT\""));
    }

    @Test
    void boundsCompletedRequestReplayCache() {
        SetupOrchestrationEventHandler handler =
                new SetupOrchestrationEventHandler(new CapturingGateway());

        for (int index = 0; index <= SetupOrchestrationEventHandler.MAX_COMPLETED_REQUESTS; index++) {
            String requestId = "request-" + index;
            handler.registerRequest(requestId, "customer-1");
            handler.emitSetupOrchestrationComplete(requestId, true, "Done", null);
        }

        assertEquals(
                SetupOrchestrationEventHandler.MAX_COMPLETED_REQUESTS,
                handler.completedRequestCount());
    }

    private static final class CapturingGateway implements RealtimeGateway {
        private String lastRoom;
        private String lastEvent;
        private String lastPayload;
        private final List<Consumer<RealtimeConnection>> listeners = new CopyOnWriteArrayList<>();

        @Override
        public void addConnectionListener(Consumer<RealtimeConnection> listener) {
            listeners.add(listener);
        }

        @Override
        public void removeConnectionListener(Consumer<RealtimeConnection> listener) {
            listeners.remove(listener);
        }

        @Override
        public void broadcast(String room, String event, Object... payload) {
            lastRoom = room;
            lastEvent = event;
            lastPayload = payload == null || payload.length == 0
                    ? ""
                    : String.valueOf(payload[0]);
        }

        @Override
        public Collection<RealtimeConnection> connectionsInRoom(String room) {
            return List.of();
        }
    }
}
