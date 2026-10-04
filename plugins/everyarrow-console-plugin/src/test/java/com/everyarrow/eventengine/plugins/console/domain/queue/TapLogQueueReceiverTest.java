package com.everyarrow.eventengine.plugins.console.domain.queue;

import com.everyarrow.eventengine.plugins.console.domain.logs.LogsEventManager;
import com.everyarrow.eventengine.plugins.console.domain.logs.PipelineExecutionKey;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TapLogQueueReceiverTest {

    @Test
    void processStatusMessageAcceptsRunnerPipelineStatusEnvelope() {
        LogsEventManager manager = new LogsEventManager();
        AtomicReference<PipelineExecutionKey> seenKey = new AtomicReference<>();
        AtomicReference<String> seenStatus = new AtomicReference<>();
        manager.addPipelineStatusUpdateListener((key, status) -> {
            seenKey.set(key);
            seenStatus.set(status);
        });

        TapLogQueueReceiver receiver = new TapLogQueueReceiver(manager);
        receiver.processStatusMessage(runnerStatusEnvelope());

        assertEquals(new PipelineExecutionKey("group-exec-1", "meta-1", "pipe-exec-1"), seenKey.get());
        assertEquals("SUCCESSFUL", seenStatus.get());
        receiver.close();
    }

    @Test
    void processStatusMessageAcceptsRunnerErrorCountEnvelope() {
        LogsEventManager manager = new LogsEventManager();
        AtomicReference<PipelineExecutionKey> seenKey = new AtomicReference<>();
        AtomicInteger seenCount = new AtomicInteger(-1);
        manager.addErrorCountUpdateListener((key, errorCount) -> {
            seenKey.set(key);
            seenCount.set(errorCount);
        });

        TapLogQueueReceiver receiver = new TapLogQueueReceiver(manager);
        receiver.processStatusMessage(runnerErrorCountEnvelope());

        assertEquals(new PipelineExecutionKey("group-exec-1", "meta-1", "pipe-exec-1"), seenKey.get());
        assertEquals(7, seenCount.get());
        receiver.close();
    }

    @Test
    void processStatusMessageKeepsLegacyMessageTypeSupport() {
        LogsEventManager manager = new LogsEventManager();
        AtomicReference<String> seenStatus = new AtomicReference<>();
        manager.addPipelineGroupStatusUpdateListener((groupExecutionId, status) -> seenStatus.set(status));

        JsonObject payload = new JsonObject();
        payload.addProperty("pipelineGroupExecutionId", "group-exec-1");
        payload.addProperty("pipelineGroupStatus", "RUNNING");
        JsonObject message = new JsonObject();
        message.addProperty("messageType", "update_pipeline_group_status");
        message.add("payload", payload);

        TapLogQueueReceiver receiver = new TapLogQueueReceiver(manager);
        receiver.processStatusMessage(message);

        assertEquals("RUNNING", seenStatus.get());
        receiver.close();
    }

    private JsonObject runnerStatusEnvelope() {
        JsonObject pipeline = new JsonObject();
        pipeline.addProperty("metadataId", "meta-1");
        pipeline.addProperty("instrumentationId", "job-1");
        pipeline.addProperty("executionId", "pipe-exec-1");

        JsonObject instrumentation = new JsonObject();
        instrumentation.addProperty("pipelineGroupExecutionId", "group-exec-1");
        instrumentation.add("pipelines", arrayOf(pipeline));

        JsonObject params = new JsonObject();
        params.addProperty("pipelineMetadataGroupId", "group-1");
        params.addProperty("pipelineMetadataId", "meta-1");
        params.addProperty("pipelineStatus", "SUCCESSFUL");
        params.add("instrumentation", instrumentation);

        JsonObject message = new JsonObject();
        message.addProperty("serviceType", "pipeline.status");
        message.add("params", params);
        return message;
    }

    private JsonObject runnerErrorCountEnvelope() {
        JsonObject params = new JsonObject();
        params.addProperty("pipelineGroupExecutionId", "group-exec-1");
        params.addProperty("pipelineMetadataId", "meta-1");
        params.addProperty("pipelineExecutionId", "pipe-exec-1");
        params.addProperty("errorCount", 7);

        JsonObject message = new JsonObject();
        message.addProperty("serviceType", "pipeline.error_count");
        message.add("params", params);
        return message;
    }

    private com.google.gson.JsonArray arrayOf(JsonObject object) {
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        array.add(object);
        return array;
    }
}