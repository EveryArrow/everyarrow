package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.io.TargetDefinitionException;
import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.everyarrow.dittoe.schema.Resource;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SavedRunPreparationTest {
    @Test
    void validatesBothRolesThroughAnArbitraryConnectorAndClosesThem() {
        List<String> events = new ArrayList<>();
        SavedRunPreparation preflight = preflight(events, null, null);
        preflight.prepare(pipelines("source", "target"));
        assertEquals(List.of("init:source", "test:source", "resource:source", "close:source",
                "init:target", "test:target", "resource:target", "close:target",
                "init:target", "prepare:target", "close:target"), events);
    }

    @Test
    void sharedConnectionsAreTestedOnceButEveryResourceIsChecked() {
        List<String> events = new ArrayList<>();
        SavedRunPreparation preflight = preflight(events, null, null);
        JsonArray pipelines = pipelines("shared", "shared");
        preflight.prepare(pipelines);
        assertEquals(1, events.stream().filter(e -> e.startsWith("test:")).count());
        assertEquals(2, events.stream().filter(e -> e.startsWith("resource:")).count());
        preflight.prepare(pipelines);
        assertEquals(2, events.stream().filter(e -> e.startsWith("test:")).count());
    }

    @Test
    void failingSourceStopsBeforeTargetAndSanitizesProviderError() {
        List<String> events = new ArrayList<>();
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> preflight(events, "source", null).prepare(pipelines("source", "target")));
        assertTrue(failure.getMessage().contains("source"));
        assertFalse(failure.toString().contains("private-secret"));
        assertNull(failure.getCause());
        assertEquals(List.of("init:source", "test:source", "close:source"), events);
    }

    @Test
    void failingTargetAlsoBlocksTheRun() {
        List<String> events = new ArrayList<>();
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> preflight(events, "target", null).prepare(pipelines("source", "target")));
        assertTrue(failure.getMessage().contains("target"));
        assertEquals("close:target", events.getLast());
    }

    @Test
    void connectorResourceHookCanRejectAnOtherwiseHealthyConnection() {
        List<String> events = new ArrayList<>();
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> preflight(events, null, "target").prepare(pipelines("source", "target")));
        assertTrue(failure.getMessage().contains("Resource prerequisite missing"));
        assertEquals("close:target", events.getLast());
    }

    @Test
    void unsupportedConnectionTestsDoNotPass() {
        SavedRunPreparation preflight = new SavedRunPreparation((resource, defaults, source) ->
                new StubServer("unsupported", new ArrayList<>(), null, null) {
                    @Override public void testConnection() { throw new UnsupportedOperationException(); }
                });
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> preflight.prepare(pipelines("source", "target"))).getMessage().contains("does not support"));
    }

    private static SavedRunPreparation preflight(List<String> events, String failedConnection, String failedResource) {
        return new SavedRunPreparation((resource, defaults, source) -> new StubServer(
                resource.getAsJsonObject("server").get("name").getAsString(), events, failedConnection, failedResource));
    }

    private static class StubServer extends IOServer {
        private final String name;
        private final List<String> events;
        private final String failedConnection;
        private final String failedResource;
        StubServer(String name, List<String> events, String failedConnection, String failedResource) throws ExecutionException {
            super(null, null);
            this.name = name;
            this.events = events;
            this.failedConnection = failedConnection;
            this.failedResource = failedResource;
            setResource(new Resource());
        }
        @Override public void init() { events.add("init:" + name); }
        @Override public void testConnection() {
            events.add("test:" + name);
            if (name.equals(failedConnection)) { throw new IllegalStateException("private-secret"); }
        }
        @Override public void validateResourcePrerequisites(Resource resource) {
            assertSame(getResource(), resource);
            events.add("resource:" + name);
            if (name.equals(failedResource)) { throw new TargetDefinitionException("Resource prerequisite missing"); }
        }
        @Override public void close() { events.add("close:" + name); }
        @Override public void prepareTargetResource(Resource resource) { events.add("prepare:" + name); }
    }

    private static JsonArray pipelines(String source, String target) {
        JsonObject pipeline = new JsonObject();
        pipeline.add("sourceResourceToProcess", resource(source));
        pipeline.add("targetResourceToProcess", resource(target));
        JsonArray result = new JsonArray();
        result.add(pipeline);
        return result;
    }
    private static JsonObject resource(String name) {
        JsonObject server = new JsonObject();
        server.addProperty("name", name);
        server.addProperty("type", "arbitrary-test-connector");
        server.add("connectionDetails", new JsonObject());
        JsonObject resource = new JsonObject();
        resource.add("server", server);
        return resource;
    }
}
