package com.everyarrow.eventengine.plugins.console;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.console.domain.PostgresHelper;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PipelineGroupExecutionDagTest {
    private static final String GROUP_ID = "group-metadata-1";
    private static final String GROUP_EXECUTION_ID = "group-execution-1";
    private static final String PIPELINE_METADATA_ID = "pipeline-metadata-1";
    private static final String PIPELINE_EXECUTION_ID = "pipeline-execution-1";
    private static final String INSTRUMENT_UNIT_ID = "instrument-unit-1";

    @Test
    void closedChildExecutionRendersSuccessfulNode() throws Exception {
        Environment.put("EA_EVENT_MANAGER_SERVICE_API_KEY", "test-service-key");
        try {
            DagEngine engine = new DagEngine();
            ServiceCall call = new ServiceCall(engine);
            JsonObject params = new JsonObject();
            params.addProperty("customer_id", "customer-1");
            params.addProperty("project_id", "project-1");
            params.addProperty("groupId", GROUP_ID);
            params.addProperty("executionId", GROUP_EXECUTION_ID);
            call.setParams(params);

            JsonArray dag = JsonParser.parseString(
                    new PostgresHelper(engine).getPipelineGroupExecutionDAG(call, engine))
                    .getAsJsonArray();
            JsonObject data = dag.get(0).getAsJsonObject().getAsJsonObject("data");

            assertEquals(PIPELINE_EXECUTION_ID, data.get("execution_id").getAsString());
            assertEquals("SUCCESSFUL", data.get("status").getAsString());
            assertEquals(60_000, data.get("duration").getAsInt());
        } finally {
            Environment.reset();
        }
    }

    private static final class DagEngine extends Engine {
        @Override
        public ServiceCallResponse execute(ServiceCall call) {
            return switch (call.getType()) {
                case "dittoe_swarm.pipeline.get_pipeline_metadata_group" ->
                        ServiceCallResponse.ok(call.getType(), dependencies(), 0L);
                case "perch.telemetry.get_instrument_executions" ->
                        ServiceCallResponse.ok(call.getType(), groupExecution(), 0L);
                case "perch.telemetry.get_instrument_executions_by_parent_id" ->
                        ServiceCallResponse.ok(call.getType(), childExecution(), 0L);
                default -> throw new AssertionError("Unexpected service call: " + call.getType());
            };
        }

        private static JsonObject dependencies() {
            JsonObject instrumentationProperties = new JsonObject();
            instrumentationProperties.addProperty("jobId", INSTRUMENT_UNIT_ID);
            JsonObject instrumentation = new JsonObject();
            instrumentation.addProperty("behaviorType", "Instrumentation");
            instrumentation.add("properties", instrumentationProperties);
            JsonArray behaviors = new JsonArray();
            behaviors.add(instrumentation);

            JsonObject pipeline = new JsonObject();
            pipeline.addProperty("id", PIPELINE_METADATA_ID);
            pipeline.addProperty("shortName", "pipeline-1");
            pipeline.add("behaviors", behaviors);
            JsonArray pipelines = new JsonArray();
            pipelines.add(pipeline);

            JsonObject dependencies = new JsonObject();
            dependencies.add("pipelineMetadataList", pipelines);
            dependencies.add("dependencies", new JsonArray());
            return dependencies;
        }

        private static JsonArray groupExecution() {
            JsonObject execution = new JsonObject();
            execution.addProperty("id", GROUP_EXECUTION_ID);
            execution.addProperty("start_time", "2026-07-05T16:30:00");
            JsonArray executions = new JsonArray();
            executions.add(execution);
            return executions;
        }

        private static JsonArray childExecution() {
            JsonObject execution = new JsonObject();
            execution.addProperty("id", PIPELINE_EXECUTION_ID);
            execution.addProperty("parent_id", GROUP_EXECUTION_ID);
            execution.addProperty("instrument_unit_id", INSTRUMENT_UNIT_ID);
            execution.addProperty("start_time", "2026-07-05T16:31:00");
            execution.addProperty("end_time", "2026-07-05T16:32:00");
            JsonArray executions = new JsonArray();
            executions.add(execution);
            return executions;
        }
    }
}
