package com.everyarrow.dittoe.swarm.runner.manager.queue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.everyarrow.dittoe.swarm.runner.instrumentation.Instrumentation;
import com.everyarrow.dittoe.swarm.runner.instrumentation.Pipeline;
import com.everyarrow.dittoe.swarm.runner.instrumentation.Task;
import com.everyarrow.dittoe.swarm.runner.config.ProviderType;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for QueueManager message building and resolution logic.
 *
 * Uses a minimal concrete stub so we can test the protected helper methods
 * without requiring ActiveMQ, EC2, or any real infrastructure.
 */
class QueueManagerTest {

    /**
     * Concrete stub that exposes the protected helpers for testing.
     * Abstract send/listen methods are no-ops.
     */
    static class TestableQueueManager extends QueueManager {

        @Override
        protected String getRunnerInstanceId() {
            return "i-test123";
        }

        @Override
        protected ProviderType getInstanceProvider() {
            return ProviderType.DOCKER;
        }

        // Expose protected helpers as public for testing
        public JsonObject testWrapInEnvelope(String serviceType, JsonObject params) {
            return wrapInEnvelope(serviceType, params);
        }

        public JsonObject testBuildHeartbeatMessage(String groupId, String metadataId,
                String groupExecutionId, String pipelineExecutionId, String instanceId) {
            return buildHeartbeatMessage(groupId, metadataId,
                    groupExecutionId, pipelineExecutionId, instanceId);
        }

        public JsonObject testBuildPipelineCompletedMessage(String groupId, String metadataId,
                Instrumentation instrumentation, boolean shortLived, String status, String message) {
            return buildPipelineCompletedMessage(groupId, metadataId, instrumentation, shortLived, status, message);
        }

        public JsonObject testBuildLogMessage(String groupExecId, String metadataId, String execId, List<String> logs) {
            return buildLogMessage(groupExecId, metadataId, execId, logs);
        }

        public JsonObject testBuildErrorCountMessage(String groupExecId, String metadataId, String execId, int count) {
            return buildErrorCountMessage(groupExecId, metadataId, execId, count);
        }

        public JsonObject testResolveMessage(String body) {
            return resolveMessage(body);
        }

        public boolean testHandleMessage(JsonObject json) {
            return handleMessage(json);
        }

        // -- abstract method stubs (not tested here) --
        @Override
        public void sendPipelineCompletedMessage(String g, String m, Instrumentation i, boolean s, String st,
                String msg) {
        }

        @Override
        public void sendInstanceMessage(MessageType t) {
        }

        @Override
        public void listen() {
        }

        @Override
        public void stopAccepting() {
        }

        @Override
        public void sendLogMessage(String g, String m, String e, List<String> l) {
        }

        @Override
        public void sendErrorCountMessage(String g, String m, String e, int c) {
        }

        @Override
        public void sendHeartbeat(String g, String m, String ge, String pe, String i) {
        }

        @Override
        public void shutdown() {
        }
    }

    private TestableQueueManager qm;

    @BeforeEach
    void setUp() {
        qm = new TestableQueueManager();
    }

    // ------------------------------------------------------------------
    // wrapInEnvelope
    // ------------------------------------------------------------------
    @Test
    void wrapInEnvelope_producesCorrectStructure() {
        JsonObject params = new JsonObject();
        params.addProperty("key", "value");

        JsonObject envelope = qm.testWrapInEnvelope("test.type", params);

        assertEquals("test.type", envelope.get("serviceType").getAsString());
        assertTrue(envelope.has("params"));
        assertEquals("value", envelope.getAsJsonObject("params").get("key").getAsString());
    }

    // ------------------------------------------------------------------
    // buildHeartbeatMessage
    // ------------------------------------------------------------------
    @Test
    void buildHeartbeatMessage_format() {
        JsonObject envelope = qm.testBuildHeartbeatMessage(
                "group-1", "meta-1", "group-exec-1", "attempt-1", "i-abc123");

        assertEquals("pipeline.heartbeat", envelope.get("serviceType").getAsString());

        JsonObject params = envelope.getAsJsonObject("params");
        assertEquals("runner_status", params.get("action").getAsString());
        assertEquals("group-1", params.get("pipelineMetadataGroupId").getAsString());
        assertEquals("meta-1", params.get("pipelineMetadataId").getAsString());
        assertEquals("group-exec-1", params.get("groupExecutionId").getAsString());
        assertEquals("attempt-1", params.get("pipelineExecutionId").getAsString());
        assertEquals("i-abc123", params.get("instanceId").getAsString());
    }

    @Test
    void buildPipelineCompletedMessage_routesThroughSwarmDispatch() {
        Instrumentation instrumentation = new Instrumentation("group-1");
        instrumentation.setCustomerId("customer-1");
        instrumentation.setProjectId("project-1");
        instrumentation.setUserId("user-1");
        instrumentation.setGroupInstrumentationId("group-inst-1");
        instrumentation.setGroupExecutionId("group-exec-1");
        instrumentation.getPipelineInstrumentations().add(
                new Pipeline("meta-1", "pipeline-inst-1", "attempt-1"));

        JsonObject envelope = qm.testBuildPipelineCompletedMessage(
                "group-1", "meta-1", instrumentation, true, "SUCCESSFUL", null);

        assertEquals("pipeline.status", envelope.get("serviceType").getAsString());

        JsonObject params = envelope.getAsJsonObject("params");
        assertEquals("runner_status", params.get("action").getAsString());
        assertEquals("pipeline_completed", params.get("legacyMessageType").getAsString());
        assertEquals("SUCCESSFUL", params.get("pipelineStatus").getAsString());
        assertEquals("meta-1", params.get("pipelineMetadataId").getAsString());
        assertEquals("DOCKER", params.get("instanceProvider").getAsString());
        assertEquals("i-test123", params.get("instanceId").getAsString());
        assertEquals("project-1", params.get("projectId").getAsString());
        assertEquals("group-exec-1", params.get("groupExecutionId").getAsString());
        assertEquals("attempt-1", params.get("pipelineExecutionId").getAsString());
    }

    // ------------------------------------------------------------------
    // buildLogMessage
    // ------------------------------------------------------------------
    @Test
    void buildLogMessage_format() {
        List<String> lines = List.of("line1", "line2", "line3");
        JsonObject envelope = qm.testBuildLogMessage("gexec-1", "meta-1", "exec-1", lines);

        assertEquals("pipeline.log", envelope.get("serviceType").getAsString());

        JsonObject params = envelope.getAsJsonObject("params");
        assertEquals("gexec-1", params.get("pipelineGroupExecutionId").getAsString());
        assertEquals("meta-1", params.get("pipelineMetadataId").getAsString());
        assertEquals("exec-1", params.get("pipelineExecutionId").getAsString());
        assertTrue(params.has("timestamp"));

        JsonArray logs = params.getAsJsonArray("logs");
        assertEquals(3, logs.size());
        assertEquals("line1", logs.get(0).getAsString());
        assertEquals("line3", logs.get(2).getAsString());
    }

    @Test
    void buildLogMessage_emptyLogs() {
        JsonObject envelope = qm.testBuildLogMessage("g", "m", "e", List.of());

        JsonArray logs = envelope.getAsJsonObject("params").getAsJsonArray("logs");
        assertEquals(0, logs.size());
    }

    // ------------------------------------------------------------------
    // buildErrorCountMessage
    // ------------------------------------------------------------------
    @Test
    void buildErrorCountMessage_format() {
        JsonObject envelope = qm.testBuildErrorCountMessage("gexec-1", "meta-1", "exec-1", 42);

        assertEquals("pipeline.error_count", envelope.get("serviceType").getAsString());

        JsonObject params = envelope.getAsJsonObject("params");
        assertEquals(42, params.get("errorCount").getAsInt());
        assertTrue(params.has("timestamp"));
    }

    @Test
    void buildErrorCountMessage_zeroErrors() {
        JsonObject envelope = qm.testBuildErrorCountMessage("g", "m", "e", 0);
        assertEquals(0, envelope.getAsJsonObject("params").get("errorCount").getAsInt());
    }

    @Test
    void buildPipelineCompletedMessage_includesConsoleConsumableInstrumentation() {
        Instrumentation instrumentation = new Instrumentation("group-1");
        instrumentation.setCustomerId("customer-1");
        instrumentation.setProjectId("project-1");
        instrumentation.setUserId("user-1");
        instrumentation.setGroupInstrumentationId("group-unit-1");
        instrumentation.setGroupExecutionId("group-exec-1");
        Pipeline pipeline = new Pipeline("meta-1", "job-1", "pipe-exec-1");
        pipeline.getTasks().put("Pipeline Queued", new Task("task-1", "task-exec-1"));
        instrumentation.getPipelineInstrumentations().add(pipeline);

        JsonObject envelope = qm.buildPipelineCompletedMessage(
                "group-1", "meta-1", instrumentation, true, "SUCCESSFUL", null);

        assertEquals("pipeline.status", envelope.get("serviceType").getAsString());
        JsonObject params = envelope.getAsJsonObject("params");
        assertEquals("SUCCESSFUL", params.get("pipelineStatus").getAsString());

        JsonObject payloadInstrumentation = params.getAsJsonObject("instrumentation");
        assertEquals("user-1", payloadInstrumentation.get("principalId").getAsString());
        assertEquals("project-1", params.get("projectId").getAsString());
        assertEquals("group-unit-1", payloadInstrumentation.get("pipelineGroupInstrumentationId").getAsString());
        assertEquals("group-exec-1", payloadInstrumentation.get("pipelineGroupExecutionId").getAsString());
        JsonObject payloadPipeline = payloadInstrumentation.getAsJsonArray("pipelines").get(0).getAsJsonObject();
        assertEquals("meta-1", payloadPipeline.get("metadataId").getAsString());
        assertEquals("job-1", payloadPipeline.get("instrumentationId").getAsString());
        assertEquals("pipe-exec-1", payloadPipeline.get("executionId").getAsString());
    }

    // ------------------------------------------------------------------
    // resolveMessage
    // ------------------------------------------------------------------
    @Test
    void resolveMessage_validEnvelope() {
        String json = "{\"serviceType\":\"pipeline.execute\",\"params\":{\"foo\":\"bar\"}}";
        JsonObject result = qm.testResolveMessage(json);

        assertNotNull(result);
        assertEquals("pipeline.execute", result.get("serviceType").getAsString());
        assertEquals("bar", result.getAsJsonObject("params").get("foo").getAsString());
    }

    @Test
    void resolveMessage_invalidJson_returnsNull() {
        assertNull(qm.testResolveMessage("this is not json"));
    }

    @Test
    void resolveMessage_missingServiceType_returnsNull() {
        String json = "{\"params\":{\"foo\":\"bar\"}}";
        assertNull(qm.testResolveMessage(json));
    }

    @Test
    void resolveMessage_missingParams_returnsNull() {
        String json = "{\"serviceType\":\"pipeline.execute\"}";
        assertNull(qm.testResolveMessage(json));
    }

    @Test
    void resolveMessage_emptyString_returnsNull() {
        assertNull(qm.testResolveMessage(""));
    }

    // ------------------------------------------------------------------
    // handleMessage
    // ------------------------------------------------------------------
    @Test
    void handleMessage_unknownServiceType_returnsFalse() {
        JsonObject msg = new JsonObject();
        msg.addProperty("serviceType", "some.unknown.type");
        msg.add("params", new JsonObject());

        assertFalse(qm.testHandleMessage(msg));
    }
}
