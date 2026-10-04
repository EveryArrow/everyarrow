package com.everyarrow.eventengine.plugins.swarm;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.EventManagerServiceIdentity;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.swarm.domain.SwarmProvisioningWorkflow;
import com.everyarrow.eventengine.plugins.swarm.processors.SwarmCommandProcessor;
import com.everyarrow.eventengine.plugins.swarm.processors.SwarmScheduleProcessor;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.queues.QueueProducer;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SwarmProvisioningHandlerTest {
    @Test
    void preparationFailureStopsBeforePerchOrRunnerProvisioning() throws Exception {
        JsonObject group = JsonParser.parseString("{\"pipelineMetadataList\":[{\"id\":\"saved-pipeline\"}]}").getAsJsonObject();
        JsonObject failure = JsonParser.parseString("{\"success\":false,\"error\":\"Dataset creation denied\"}").getAsJsonObject();
        FakeEngine engine = new FakeEngine(Map.of(
                "dittoe_swarm.pipeline.get_pipeline_metadata_group", group,
                "dittoe.run.prepare_saved", failure));
        JsonObject params = JsonParser.parseString("""
                {"action":"execute_group","group_id":"group-1","project_id":"project-1",
                 "customer_id":"customer-1","principal_id":"principal-1"}
                """).getAsJsonObject();
        JsonObject result = new SwarmCommandProcessor(engine).dispatch(params, null, null);
        assertFalse(result.get("success").getAsBoolean());
        assertEquals("Dataset creation denied", result.get("error").getAsString());
        assertEquals(List.of("dittoe_swarm.pipeline.get_pipeline_metadata_group", "dittoe.run.prepare_saved"),
                engine.calls.stream().map(ServiceCall::getType).toList());
        assertEquals(group.get("pipelineMetadataList"), engine.firstParams("dittoe.run.prepare_saved").get("pipelineMetadataList"));
    }

    @org.junit.jupiter.api.BeforeEach
    void configureDockerRunnerProvider() {
        useDockerRunnerProvider();
    }

    @org.junit.jupiter.api.AfterEach
    void resetEnvironment() {
        Environment.reset();
    }

    @Test
    void createRunnerCredentialReturnsTopLevelOneTimeKey() throws Exception {
        Map<String, JsonObject> responses = new HashMap<>();
        JsonObject keyResult = new JsonObject();
        keyResult.addProperty("id", "credential-1");
        keyResult.addProperty("key", "resolved-key");
        responses.put("security.access_control.api_key_create|principal-1|console-1", keyResult);

        FakeEngine engine = new FakeEngine(responses);
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);

        Object credential = invokeCreateRunnerCredential(workflow, "principal-1", "customer-1", "console-1");
        assertEquals("resolved-key", invokeCredentialAccessor(credential, "key"));
        assertEquals("credential-1", invokeCredentialAccessor(credential, "id"));
    }

    @Test
    void createRunnerCredentialReturnsNestedOneTimeKey() throws Exception {
        Map<String, JsonObject> responses = new HashMap<>();
        JsonObject keyResult = new JsonObject();
        JsonObject data = new JsonObject();
        data.addProperty("id", "credential-2");
        data.addProperty("key", "nested-key");
        keyResult.add("data", data);
        responses.put("security.access_control.api_key_create|principal-2|console-2", keyResult);

        FakeEngine engine = new FakeEngine(responses);
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);

        Object credential = invokeCreateRunnerCredential(workflow, "principal-2", "customer-2", "console-2");
        assertEquals("nested-key", invokeCredentialAccessor(credential, "key"));
        assertEquals("credential-2", invokeCredentialAccessor(credential, "id"));
    }


    @Test
    void createRunnerCredentialReturnsNullWhenSecurityDoesNotReturnKey() throws Exception {
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(new FakeEngine(Map.of()));

        assertNull(invokeCreateRunnerCredential(workflow, "principal-3", "customer-3", "console-3"));
    }

    @Test
    void buildUserDataInjectsConfiguredBrokerAndConsoleHost() throws Exception {
        useDockerRunnerProvider();
        Environment.put("JMS_BROKER_URL", "tcp://127.0.0.1:61616");
        Environment.put("SWARM_AMQ_HOST", "172.31.31.4");

        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(null);
        Method buildUserData = SwarmProvisioningWorkflow.class.getDeclaredMethod("buildUserData");
        buildUserData.setAccessible(true);

        String encoded = (String) buildUserData.invoke(workflow);
        String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);

        assertTrue(decoded.contains("amqPrivateIp='172.31.31.4'"));
        assertTrue(decoded.contains("CONSOLE_SERVICE_HOST='172.31.31.4'"));
    }

    @Test
    void buildUserDataDefaultsInstrumentationToEventManagerRoute() throws Exception {
        useDockerRunnerProvider();

        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(null);
        Method buildUserData = SwarmProvisioningWorkflow.class.getDeclaredMethod("buildUserData");
        buildUserData.setAccessible(true);

        String encoded = (String) buildUserData.invoke(workflow);
        String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);

        assertTrue(decoded.contains("INSTRUMENTATION_URI='https://dev.backend.everyarrow.io/ea-console'"));
    }

    @Test
    void buildUserDataTrimsInstrumentationEventSuffix() throws Exception {
        useDockerRunnerProvider();
        Environment.put("PERCH_INSTRUMENTATION_URI", "https://dev.backend.everyarrow.io/ea-console/event");

        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(null);
        Method buildUserData = SwarmProvisioningWorkflow.class.getDeclaredMethod("buildUserData");
        buildUserData.setAccessible(true);

        String encoded = (String) buildUserData.invoke(workflow);
        String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);

        assertTrue(decoded.contains("INSTRUMENTATION_URI='https://dev.backend.everyarrow.io/ea-console'"));
    }

    @Test
    void buildUserDataRewritesLegacyProductionInstrumentationRoute() throws Exception {
        useDockerRunnerProvider();
        Environment.put("PERCH_INSTRUMENTATION_URI", "https://dev.backend.everyarrow.io/production/event");

        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(null);
        Method buildUserData = SwarmProvisioningWorkflow.class.getDeclaredMethod("buildUserData");
        buildUserData.setAccessible(true);

        String encoded = (String) buildUserData.invoke(workflow);
        String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);

        assertTrue(decoded.contains("INSTRUMENTATION_URI='https://dev.backend.everyarrow.io/ea-console'"));
    }

    @Test
    void sendRunPipelineMessageBuildsPayloadRunnerCanParse() throws Exception {
        CapturingQueueProducer producer = new CapturingQueueProducer();
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(new FakeEngine(Map.of(), producer));

        invokeSendRunPipelineMessage(workflow, pipelinePerch());

        assertEquals("runner-queue", producer.destination);
        JsonObject message = JsonParser.parseString(producer.body()).getAsJsonObject();
        assertEquals("pipeline.execute", message.get("serviceType").getAsString());

        JsonObject params = message.getAsJsonObject("params");
        assertEquals("i-runner-1", params.get("instanceId").getAsString());
        assertEquals("group-1", params.get("pipelineMetadataGroupId").getAsString());
        assertEquals("project-1", params.get("projectId").getAsString());
        assertEquals("meta-1", params.get("pipelineMetadataId").getAsString());
        assertEquals("group-exec-1", params.get("groupExecutionId").getAsString());
        assertEquals("job-exec-1", params.get("pipelineExecutionId").getAsString());
        assertEquals("/efs/pipelines", params.get("baseDir").getAsString());

        JsonObject instrumentation = params.getAsJsonObject("instrumentation");
        assertEquals("principal-1", instrumentation.get("principalId").getAsString());
        assertEquals("principal-1", instrumentation.get("userId").getAsString());
        assertEquals("group-unit-1", instrumentation.get("pipelineGroupInstrumentationId").getAsString());
        assertEquals("group-exec-1", instrumentation.get("pipelineGroupExecutionId").getAsString());
        assertEquals("datamover-key", instrumentation.get("userDatamoverApiKey").getAsString());
        assertEquals("perch-key", instrumentation.get("userPerchApiKey").getAsString());

        JsonObject pipeline = instrumentation.getAsJsonArray("pipelines").get(0).getAsJsonObject();
        assertEquals("meta-1", pipeline.get("metadataId").getAsString());
        assertEquals("job-1", pipeline.get("instrumentationId").getAsString());
        assertEquals("job-exec-1", pipeline.get("executionId").getAsString());

        JsonObject task = pipeline.getAsJsonArray("tasks").get(0).getAsJsonObject();
        assertEquals("Pipeline Queued", task.get("name").getAsString());
        assertEquals("task-1", task.get("instrumentationId").getAsString());
        assertEquals("task-exec-1", task.get("executionId").getAsString());
    }

    @Test
    void sendRunPipelineMessageRejectsIncompleteRunnerInstrumentation() throws Exception {
        CapturingQueueProducer producer = new CapturingQueueProducer();
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(new FakeEngine(Map.of(), producer));
        JsonObject incomplete = pipelinePerch();
        incomplete.remove("jobExecutionId");

        InvocationTargetException thrown = assertThrows(InvocationTargetException.class,
                () -> invokeSendRunPipelineMessage(workflow, incomplete));

        assertInstanceOf(IllegalStateException.class, thrown.getCause());
        assertEquals("runner payload missing pipelineExecutionId", thrown.getCause().getMessage());
        assertNull(producer.body);
    }

    @Test
    void launchGroupPrefersPrincipalIdOverLegacyUserIdForReadyLock() throws Exception {
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        JsonObject params = groupLaunchParams();
        params.addProperty("principal_id", "principal-1");
        params.addProperty("userId", "legacy-user-1");

        ServiceCall call = new ServiceCall();
        call.setParams(params);

        JsonObject result = workflow.launchGroup(call);

        assertEquals(true, result.get("success").getAsBoolean());
        JsonObject readyParams = engine.firstParams("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines");
        assertEquals("principal-1", readyParams.get("started_by_principal_id").getAsString());
        assertEquals("principal-1", readyParams.get("started_by_id").getAsString());
    }

    @Test
    void launchGroupUsesLegacyUserIdAsTemporaryPrincipalFallback() throws Exception {
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        JsonObject params = groupLaunchParams();

        ServiceCall call = new ServiceCall();
        call.setParams(params);

        JsonObject result = workflow.launchGroup(call);

        assertEquals(true, result.get("success").getAsBoolean());
        JsonObject readyParams = engine.firstParams("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines");
        assertEquals("user-1", readyParams.get("started_by_principal_id").getAsString());
        assertEquals("user-1", readyParams.get("started_by_id").getAsString());
    }

    @Test
    void launchGroupRejectsMissingRunnerProviderBeforeCallingTheEngine() {
        Environment.reset();
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        ServiceCall call = new ServiceCall();
        call.setParams(groupLaunchParams());

        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> workflow.launchGroup(call));

        assertEquals(
                "A DITTOE runner provider is required; select DOCKER or EC2, or configure SWARM_RUNNER_PROVIDER",
                thrown.getMessage());
        assertTrue(engine.calls.isEmpty());
    }

    @Test
    void launchGroupRejectsUnsupportedRunnerProviderBeforeCallingTheEngine() {
        Environment.reset();
        Environment.put("SWARM_RUNNER_PROVIDER", "automatic");
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        ServiceCall call = new ServiceCall();
        call.setParams(groupLaunchParams());

        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> workflow.launchGroup(call));

        assertTrue(thrown.getMessage().contains("expected DOCKER or EC2"));
        assertTrue(engine.calls.isEmpty());
    }

    @Test
    void launchGroupRejectsDockerProviderWithoutRunnerIdBeforeCallingTheEngine() {
        Environment.reset();
        Environment.put("SWARM_RUNNER_PROVIDER", "DOCKER");
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        ServiceCall call = new ServiceCall();
        call.setParams(groupLaunchParams());

        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> workflow.launchGroup(call));

        assertEquals(
                "DOCKER runner pool is not configured (missing SWARM_DOCKER_RUNNER_ID)",
                thrown.getMessage());
        assertTrue(engine.calls.isEmpty());
    }

    @Test
    void launchGroupAllowsDockerAndEc2AdaptersToBeConfiguredTogether() throws Exception {
        Environment.reset();
        Environment.put("SWARM_RUNNER_PROVIDER", "EC2");
        Environment.put("SWARM_DOCKER_RUNNER_ID", "unexpected-docker-runner");
        Environment.put("SWARM_EC2_AMI_ID", "ami-test");
        Environment.put("SWARM_EC2_SECURITY_GROUP", "sg-test");
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        ServiceCall call = new ServiceCall();
        call.setParams(groupLaunchParams());

        JsonObject result = workflow.launchGroup(call);

        assertTrue(result.get("success").getAsBoolean());
        assertEquals(1, engine.callsOf("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines").size());
    }

    @Test
    void launchGroupRejectsEc2ModeWithoutRequiredLaunchConfiguration() {
        Environment.reset();
        Environment.put("SWARM_RUNNER_PROVIDER", "EC2");
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        ServiceCall call = new ServiceCall();
        call.setParams(groupLaunchParams());

        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> workflow.launchGroup(call));

        assertTrue(thrown.getMessage().contains("SWARM_EC2_AMI_ID"));
        assertTrue(engine.calls.isEmpty());
    }

    @Test
    void launchGroupAcceptsCompleteEc2ModeWithoutLaunchingWhenNoPipelinesAreReady() throws Exception {
        Environment.reset();
        Environment.put("SWARM_RUNNER_PROVIDER", "ec2");
        Environment.put("SWARM_EC2_AMI_ID", "ami-test");
        Environment.put("SWARM_EC2_SECURITY_GROUP", "sg-test");
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        ServiceCall call = new ServiceCall();
        call.setParams(groupLaunchParams());

        JsonObject result = workflow.launchGroup(call);

        assertTrue(result.get("success").getAsBoolean());
        assertEquals(1, engine.callsOf("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines").size());
    }

    @Test
    void launchGroupRejectsMissingRunnerCredentialsBeforeRunnerLaunch() throws Exception {
        useDockerRunnerProvider();
        Environment.put("CONSOLE_ID", "datamover-console");
        Environment.put("PERCH_CONSOLE_ID", "perch-console");

        Map<String, JsonObject> responses = new HashMap<>();
        JsonObject readyResult = new JsonObject();
        JsonArray pipelines = new JsonArray();
        JsonObject pipeline = new JsonObject();
        pipeline.addProperty("id", "meta-1");
        pipeline.addProperty("status", "PENDING");
        pipeline.addProperty("name", "Pipeline One");
        pipelines.add(pipeline);
        readyResult.add("pipelines", pipelines);
        responses.put("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines", readyResult);

        FakeEngine engine = new FakeEngine(responses);
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        ServiceCall call = new ServiceCall();
        call.setParams(groupLaunchParams());

        JsonObject result = workflow.launchGroup(call);

        assertEquals(false, result.get("success").getAsBoolean());
        assertEquals("Missing required runner credential(s) for runner launch", result.get("error").getAsString());
        JsonObject credentialParams = engine.firstParams("security.access_control.api_key_create");
        assertEquals("user-1", credentialParams.get("principal_id").getAsString());
    }

    @Test
    void launchGroupAcceptsReadyRowsWrappedAsPipelineMetadataRecords() throws Exception {
        useDockerRunnerProvider();
        Environment.put("CONSOLE_ID", "datamover-console");
        Environment.put("PERCH_CONSOLE_ID", "perch-console");
        Environment.put("SWARM_DOCKER_RUNNER_ID", "docker-runner");

        JsonObject readyResult = new JsonObject();
        JsonArray data = new JsonArray();
        JsonObject row = new JsonObject();
        row.addProperty("pmd_id", "meta-1");
        JsonObject pipelineMetadata = new JsonObject();
        pipelineMetadata.addProperty("shortName", "Pipeline One");
        pipelineMetadata.addProperty("name", "Pipeline One");
        data.add(row);
        row.add("pipeline_metadata", pipelineMetadata);
        readyResult.add("data", data);

        JsonObject datamoverCredential = new JsonObject();
        datamoverCredential.addProperty("id", "cred-1");
        datamoverCredential.addProperty("value", "datamover-key");
        JsonObject perchCredential = new JsonObject();
        perchCredential.addProperty("id", "cred-2");
        perchCredential.addProperty("value", "perch-key");

        Map<String, JsonObject> responses = new HashMap<>();
        responses.put("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines", readyResult);
        responses.put("security.access_control.api_key_create|user-1|datamover-console", datamoverCredential);
        responses.put("security.access_control.api_key_create|user-1|perch-console", perchCredential);

        CapturingQueueProducer producer = new CapturingQueueProducer();
        FakeEngine engine = new FakeEngine(responses, producer);
        SwarmProvisioningWorkflow workflow = new DispatchTestWorkflow(engine);
        ServiceCall call = new ServiceCall(engine);
        call.setParams(groupLaunchParams());

        JsonObject result = workflow.launchGroup(call);

        assertEquals(true, result.get("success").getAsBoolean());
        assertEquals(1, engine.callsOf("dittoe_swarm.pipeline.update_pipeline_status").size());
        JsonObject statusUpdate = engine.firstParams("dittoe_swarm.pipeline.update_pipeline_status");
        assertEquals("meta-1", statusUpdate.get("pipeline_id").getAsString());
        assertEquals("QUEUED", statusUpdate.get("status").getAsString());
        assertNotNull(producer.body);
    }

    @Test
    void launchGroupAcceptsDatabaseLockedWaitingStatus() throws Exception {
        useDockerRunnerProvider();
        Environment.put("CONSOLE_ID", "datamover-console");
        Environment.put("PERCH_CONSOLE_ID", "perch-console");
        Environment.put("SWARM_DOCKER_RUNNER_ID", "everyarrow-docker-runner");

        JsonObject readyResult = new JsonObject();
        JsonArray pipelines = new JsonArray();
        JsonObject pipeline = new JsonObject();
        pipeline.addProperty("id", "meta-1");
        pipeline.addProperty("metadata_id", "meta-1");
        pipeline.addProperty("status", "WAITING");
        pipeline.addProperty("name", "Pipeline One");
        pipelines.add(pipeline);
        readyResult.add("pipelines", pipelines);

        JsonObject datamoverCredential = new JsonObject();
        datamoverCredential.addProperty("id", "cred-1");
        datamoverCredential.addProperty("value", "datamover-key");
        JsonObject perchCredential = new JsonObject();
        perchCredential.addProperty("id", "cred-2");
        perchCredential.addProperty("value", "perch-key");

        Map<String, JsonObject> responses = new HashMap<>();
        responses.put("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines", readyResult);
        responses.put("security.access_control.api_key_create|user-1|datamover-console", datamoverCredential);
        responses.put("security.access_control.api_key_create|user-1|perch-console", perchCredential);

        CapturingQueueProducer producer = new CapturingQueueProducer();
        FakeEngine engine = new FakeEngine(responses, producer);
        SwarmProvisioningWorkflow workflow = new DispatchTestWorkflow(engine);
        ServiceCall call = new ServiceCall(engine);
        call.setParams(groupLaunchParams());

        JsonObject result = workflow.launchGroup(call);

        assertEquals(true, result.get("success").getAsBoolean());
        assertEquals(1, engine.callsOf("dittoe_swarm.pipeline.update_pipeline_status").size());
        JsonObject statusUpdate = engine.firstParams("dittoe_swarm.pipeline.update_pipeline_status");
        assertEquals("meta-1", statusUpdate.get("pipeline_id").getAsString());
        assertEquals("QUEUED", statusUpdate.get("status").getAsString());
        assertNotNull(producer.body);
    }

    @Test
    void rejectedDurableOwnershipPreventsQueuePublication() throws Exception {
        useDockerRunnerProvider();
        Environment.put("CONSOLE_ID", "datamover-console");
        Environment.put("PERCH_CONSOLE_ID", "perch-console");
        Environment.put("SWARM_DOCKER_RUNNER_ID", "everyarrow-docker-runner");

        JsonObject readyResult = new JsonObject();
        JsonArray pipelines = new JsonArray();
        JsonObject pipeline = new JsonObject();
        pipeline.addProperty("id", "meta-1");
        pipeline.addProperty("metadata_id", "meta-1");
        pipeline.addProperty("status", "WAITING");
        pipeline.addProperty("name", "Pipeline One");
        pipelines.add(pipeline);
        readyResult.add("pipelines", pipelines);

        JsonObject credential = new JsonObject();
        credential.addProperty("id", "cred-1");
        credential.addProperty("value", "runner-key");
        JsonObject rejected = new JsonObject();
        rejected.addProperty("success", true);
        rejected.addProperty("accepted", false);
        rejected.addProperty("reason", "stale_pipeline_execution");

        Map<String, JsonObject> responses = new HashMap<>();
        responses.put("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines", readyResult);
        responses.put("security.access_control.api_key_create|user-1|datamover-console", credential);
        responses.put("security.access_control.api_key_create|user-1|perch-console", credential);
        responses.put("dittoe_swarm.pipeline.update_pipeline_status", rejected);
        CapturingQueueProducer producer = new CapturingQueueProducer();
        FakeEngine engine = new FakeEngine(responses, producer);
        SwarmProvisioningWorkflow workflow = new DispatchTestWorkflow(engine);
        ServiceCall call = new ServiceCall(engine);
        call.setParams(groupLaunchParams());

        JsonObject result = workflow.launchGroup(call);

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(1, result.get("failed").getAsInt());
        assertEquals(0, result.get("launched").getAsInt());
        assertNull(producer.body);
        assertEquals(1, engine.callsOf("perch.telemetry.end_task").size());
        assertEquals(1, engine.callsOf("perch.telemetry.end_job").size());
        assertTrue(engine.firstParams("perch.telemetry.end_job").get("exception").getAsString()
                .contains("stale_pipeline_execution"));
        assertFalse(engine.callsOf("dittoe_swarm.pipeline.update_pipeline_status").isEmpty());
        JsonObject ownership = engine.firstParams("dittoe_swarm.pipeline.update_pipeline_status");
        assertEquals("QUEUED", ownership.get("status").getAsString());
        assertEquals("pipeline-exec-1", ownership.get("pipeline_execution_id").getAsString());
    }

    @Test
    void launchGroupRejectsMissingPrincipalBeforeRunnerCredentialCreation() throws Exception {
        Map<String, JsonObject> responses = new HashMap<>();
        JsonObject readyResult = new JsonObject();
        JsonArray pipelines = new JsonArray();
        JsonObject pipeline = new JsonObject();
        pipeline.addProperty("id", "meta-1");
        pipeline.addProperty("status", "PENDING");
        pipeline.addProperty("name", "Pipeline One");
        pipelines.add(pipeline);
        readyResult.add("pipelines", pipelines);
        responses.put("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines", readyResult);

        FakeEngine engine = new FakeEngine(responses);
        SwarmProvisioningWorkflow workflow = new SwarmProvisioningWorkflow(engine);
        JsonObject params = groupLaunchParams();
        params.remove("userId");
        ServiceCall call = new ServiceCall();
        call.setParams(params);

        JsonObject result = workflow.launchGroup(call);

        assertEquals(false, result.get("success").getAsBoolean());
        assertEquals("Missing principal_id for runner credential creation", result.get("error").getAsString());
        assertEquals(0, engine.callsOf("security.access_control.api_key_create").size());
    }

    @Test
    void finalStatusContinuationForwardsPrincipalIdToProvisioning() throws Exception {
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmCommandProcessor processor = new SwarmCommandProcessor(engine);
        JsonObject params = runnerStatusParams("principal-7");

        processor.dispatch(params, "pipeline.status", "queue");

        awaitCalls(engine, "swarm.provision.launch_group", 1);
        JsonObject provisionParams = engine.firstParams("swarm.provision.launch_group");
        assertEquals("principal-7", provisionParams.get("principal_id").getAsString());
        assertEquals("principal-7", provisionParams.get("userId").getAsString());
        assertEquals("project-1", provisionParams.get("project_id").getAsString());
        assertTrue(provisionParams.get("continuation").getAsBoolean());
    }

    @Test
    void timedOutStatusIsAFinalAttemptOutcome() throws Exception {
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmCommandProcessor processor = new SwarmCommandProcessor(engine);
        JsonObject params = runnerStatusParams("principal-7");
        params.addProperty("pipelineStatus", "TIMED_OUT");

        processor.dispatch(params, "pipeline.status", "queue");

        awaitCalls(engine, "swarm.provision.launch_group", 1);
        JsonObject statusUpdate = engine.firstParams("dittoe_swarm.pipeline.update_pipeline_status");
        assertEquals("TIMED_OUT", statusUpdate.get("status").getAsString());
    }

    @Test
    void staleFinalStatusDoesNotLaunchContinuation() throws Exception {
        JsonObject staleResult = new JsonObject();
        staleResult.addProperty("success", false);
        staleResult.addProperty("stale", true);
        staleResult.addProperty("group_execution_id", "current-group-exec");
        FakeEngine engine = new FakeEngine(Map.of(
                "dittoe_swarm.pipeline.update_pipeline_status", staleResult));
        SwarmCommandProcessor processor = new SwarmCommandProcessor(engine);

        JsonObject result = processor.dispatch(
                runnerStatusParams("principal-7"), "pipeline.status", "queue");

        assertTrue(result.get("stale").getAsBoolean());
        assertEquals(0, engine.callsOf("swarm.provision.launch_group").size());
        assertEquals(0, engine.callsOf("perch.job_execution.update").size());
        assertEquals(0, engine.callsOf("security.access_control.api_key_delete").size());
    }

    @Test
    void attemptFencedRejectionDoesNotRunTerminalSideEffects() throws Exception {
        JsonObject staleResult = new JsonObject();
        staleResult.addProperty("success", true);
        staleResult.addProperty("accepted", false);
        staleResult.addProperty("reason", "stale_pipeline_execution");
        FakeEngine engine = new FakeEngine(Map.of(
                "dittoe_swarm.pipeline.update_pipeline_status", staleResult));
        SwarmCommandProcessor processor = new SwarmCommandProcessor(engine);

        JsonObject result = processor.dispatch(
                runnerStatusParams("principal-7"), "pipeline.status", "queue");

        assertFalse(result.get("accepted").getAsBoolean());
        assertEquals(0, engine.callsOf("swarm.provision.launch_group").size());
        assertEquals(0, engine.callsOf("perch.job_execution.update").size());
        assertEquals(0, engine.callsOf("security.access_control.api_key_delete").size());
    }

    private static void awaitCalls(FakeEngine engine, String serviceType, int expectedCount)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2_000L;
        while (System.currentTimeMillis() < deadline) {
            if (engine.callsOf(serviceType).size() >= expectedCount) {
                return;
            }
            Thread.sleep(25L);
        }
        assertEquals(expectedCount, engine.callsOf(serviceType).size());
    }

    @Test
    void runnerStatusDoesNotOverwriteProvisionedIdentityWithUnknownAwsIdentity() throws Exception {
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmCommandProcessor processor = new SwarmCommandProcessor(engine);
        JsonObject params = runnerStatusParams("principal-7");
        params.addProperty("instanceId", "unknown");

        processor.dispatch(params, "pipeline.status", "queue");

        JsonObject statusUpdate = engine.firstParams("dittoe_swarm.pipeline.update_pipeline_status");
        assertTrue(!statusUpdate.has("instance_id"));
        assertTrue(!statusUpdate.has("instance_provider"));
    }

    @Test
    void runnerStatusForwardsExplicitRunnerIdentityAndProvider() throws Exception {
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmCommandProcessor processor = new SwarmCommandProcessor(engine);
        JsonObject params = runnerStatusParams("principal-7");
        params.addProperty("instanceId", "local-runner-1");
        params.addProperty("instanceProvider", "DOCKER");

        processor.dispatch(params, "pipeline.status", "queue");

        JsonObject statusUpdate = engine.firstParams("dittoe_swarm.pipeline.update_pipeline_status");
        assertEquals("local-runner-1", statusUpdate.get("instance_id").getAsString());
        assertEquals("DOCKER", statusUpdate.get("instance_provider").getAsString());
    }

    @Test
    void runnerStatusRejectsUnknownProviderBeforeDatabaseUpdate() {
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmCommandProcessor processor = new SwarmCommandProcessor(engine);
        JsonObject params = runnerStatusParams("principal-7");
        params.addProperty("instanceId", "runner-1");
        params.addProperty("instanceProvider", "LOCAL");

        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> processor.dispatch(params, "pipeline.status", "queue"));

        assertTrue(thrown.getMessage().contains("expected DOCKER or EC2"));
        assertTrue(engine.callsOf("dittoe_swarm.pipeline.update_pipeline_status").isEmpty());
    }

    @Test
    void scheduleProcessorRefusesAnonymousEvaluation() throws Exception {
        FakeEngine engine = new FakeEngine(Map.of());
        SwarmScheduleProcessor processor = new SwarmScheduleProcessor(engine, () -> false);

        JsonObject result = processor.evaluate(new JsonObject(), null, null);

        assertEquals(false, result.get("success").getAsBoolean());
        assertTrue(result.get("error").getAsString().contains(EventManagerServiceIdentity.API_KEY_CONFIG));
        assertEquals(0, engine.calls.size());
    }

    @Test
    void scheduleProcessorUsesEventManagerServiceIdentity() throws Exception {
        Environment.put(EventManagerServiceIdentity.API_KEY_CONFIG, "service-key-1");
        JsonObject scheduleResult = new JsonObject();
        JsonArray data = new JsonArray();
        JsonObject schedule = new JsonObject();
        schedule.addProperty("group_id", "group-1");
        schedule.addProperty("customer_id", "customer-1");
        schedule.addProperty("project_id", "project-1");
        data.add(schedule);
        scheduleResult.add("data", data);
        Map<String, JsonObject> responses = new HashMap<>();
        responses.put("dittoe_swarm.pipeline.get_pipeline_metadata_groups_schedules", scheduleResult);
        FakeEngine engine = new FakeEngine(responses);
        SwarmScheduleProcessor processor = new SwarmScheduleProcessor(engine);

        JsonObject result = processor.evaluate(new JsonObject(), null, null);

        assertEquals(true, result.get("success").getAsBoolean());
        JsonObject dispatched = engine.firstParams("swarm.command.dispatch");
        assertEquals("project-1", dispatched.get("project_id").getAsString());
        for (ServiceCall call : engine.calls) {
            assertEquals("service-key-1", call.getMetadata(EventManagerServiceIdentity.API_KEY_METADATA));
        }
    }

    @Test
    void executeGroupRequiresProjectScopeBeforeAnyDatabaseFallback() throws Exception {
        SwarmCommandProcessor processor = new SwarmCommandProcessor(new FakeEngine(Map.of()));
        JsonObject params = new JsonObject();
        params.addProperty("action", "execute_group");
        params.addProperty("group_id", "group-1");
        params.addProperty("customer_id", "customer-1");
        params.addProperty("group_execution_id", "group-exec-1");

        JsonObject result = processor.dispatch(params, "swarm.command.dispatch", "test");

        assertEquals(false, result.get("success").getAsBoolean());
        assertEquals("project_id is required", result.get("error").getAsString());
    }

    @Test
    void pluginManifestDeclaresRuntimeHealthContract() throws Exception {
        JsonObject manifest = JsonParser.parseString(new String(
                getClass().getClassLoader()
                        .getResourceAsStream("META-INF/everyarrow/plugin.json")
                        .readAllBytes(),
                StandardCharsets.UTF_8)).getAsJsonObject();

        JsonObject plugin = manifest.getAsJsonObject("plugin");
        JsonArray requiredServices = plugin.getAsJsonObject("health").getAsJsonArray("requiredServices");
        JsonArray requiredConfig = plugin.getAsJsonObject("health").getAsJsonArray("requiredConfig");

        assertTrue(contains(requiredServices, "security.access_control.api_key_create"));
        assertTrue(contains(requiredServices, "security.access_control.api_key_delete"));
        assertTrue(contains(requiredServices, "perch.telemetry.start_group"));
        assertTrue(contains(requiredServices, "perch.telemetry.start_job"));
        assertFalse(contains(requiredServices, "dittoe_swarm.pipeline.update_pipeline_metadata"));
        assertTrue(contains(requiredConfig, "JMS_BROKER_URL"));
        assertTrue(contains(requiredConfig, "SWARM_RUNNER_PROVIDER"));
        assertTrue(contains(requiredConfig, "EA_EVENT_MANAGER_SERVICE_API_KEY"));
    }

    private static Object invokeCreateRunnerCredential(
            SwarmProvisioningWorkflow workflow,
            String principalId,
            String customerId,
            String consoleId)
            throws Exception {
        Method createRunnerCredential = SwarmProvisioningWorkflow.class.getDeclaredMethod(
                "createRunnerCredential", String.class, String.class, String.class, String.class);
        createRunnerCredential.setAccessible(true);
        return createRunnerCredential.invoke(workflow, principalId, customerId, consoleId, "runner-test");
    }

    private static void useDockerRunnerProvider() {
        Environment.reset();
        Environment.put("SWARM_RUNNER_PROVIDER", "DOCKER");
        Environment.put("SWARM_DOCKER_RUNNER_ID", "everyarrow-docker-runner");
    }

    private static String invokeCredentialAccessor(Object credential, String accessor) throws Exception {
        Method method = credential.getClass().getDeclaredMethod(accessor);
        method.setAccessible(true);
        return (String) method.invoke(credential);
    }

    private static void invokeSendRunPipelineMessage(SwarmProvisioningWorkflow workflow, JsonObject pipelinePerch)
            throws Exception {
        Method send = SwarmProvisioningWorkflow.class.getDeclaredMethod(
                "sendRunPipelineMessage",
                String.class, String.class, String.class, String.class, String.class, String.class,
                String.class, String.class, String.class, String.class, String.class,
                String.class, String.class, String.class, JsonObject.class);
        send.setAccessible(true);
        send.invoke(workflow,
                "runner-queue", "meta-1", "group-1", "project-1", "group-unit-1", "group-exec-1",
                "Pipeline One", "/efs/pipelines", "1710000000000", "customer-1", "principal-1",
                "i-runner-1", "datamover-key", "perch-key", pipelinePerch);
    }

    private static JsonObject pipelinePerch() {
        JsonObject pipelinePerch = new JsonObject();
        pipelinePerch.addProperty("jobId", "job-1");
        pipelinePerch.addProperty("jobExecutionId", "job-exec-1");
        pipelinePerch.addProperty("taskId", "task-1");
        pipelinePerch.addProperty("taskExecutionId", "task-exec-1");
        return pipelinePerch;
    }

    private static JsonObject groupLaunchParams() {
        JsonObject pipeline = new JsonObject();
        pipeline.addProperty("id", "meta-1");
        pipeline.addProperty("status", "PENDING");
        pipeline.addProperty("name", "Pipeline One");

        JsonObject params = new JsonObject();
        params.addProperty("group_id", "group-1");
        params.addProperty("project_id", "project-1");
        params.addProperty("group_execution_id", "group-exec-1");
        params.addProperty("customer_id", "customer-1");
        params.addProperty("userId", "user-1");
        params.add("dag", JsonParser.parseString("[]").getAsJsonArray());
        params.getAsJsonArray("dag").add(pipeline);
        return params;
    }

    private static JsonObject runnerStatusParams(String principalId) {
        JsonObject params = new JsonObject();
        params.addProperty("pipelineMetadataId", "meta-1");
        params.addProperty("pipelineMetadataGroupId", "group-1");
        params.addProperty("projectId", "project-1");
        params.addProperty("pipelineStatus", "SUCCESSFUL");

        JsonObject instrumentation = new JsonObject();
        instrumentation.addProperty("customerId", "customer-1");
        instrumentation.addProperty("principalId", principalId);
        instrumentation.addProperty("pipelineGroupExecutionId", "group-exec-1");

        JsonArray pipelines = new JsonArray();
        JsonObject pipeline = new JsonObject();
        pipeline.addProperty("metadataId", "meta-1");
        pipeline.addProperty("executionId", "pipeline-exec-1");
        pipelines.add(pipeline);
        instrumentation.add("pipelines", pipelines);
        params.add("instrumentation", instrumentation);
        return params;
    }

    private static boolean contains(JsonArray array, String value) {
        for (var element : array) {
            if (value.equals(element.getAsString())) {
                return true;
            }
        }
        return false;
    }

    /** Dispatch tests isolate workspace IO; they do not prove PMD staging. */
    private static final class DispatchTestWorkflow extends SwarmProvisioningWorkflow {
        private DispatchTestWorkflow(Engine engine) {
            super(engine);
            Environment.put("EFS_MOUNT_PATH", "/test/workspace");
            Environment.put("EA_PERCH_RUNTIME_ENV", "test");
        }

        @Override
        protected String prepareEfs(String mount, String customerId, String projectId,
                String groupId, String executionId, String startTime, String metadataId) {
            return "/test/workspace/pipelines";
        }
    }

    private static final class FakeEngine extends Engine {
        private final Map<String, JsonObject> responses;
        private final QueueProducer producer;
        private final List<ServiceCall> calls = Collections.synchronizedList(new ArrayList<>());

        private FakeEngine(Map<String, JsonObject> responses) {
            this(responses, null);
        }

        private FakeEngine(Map<String, JsonObject> responses, QueueProducer producer) {
            this.responses = responses;
            this.producer = producer;
            ServiceCallDefinition executionLookup = ServiceCallDefinition.fromDb(
                    "perch.telemetry.get_instrument_executions",
                    "EveryArrow",
                    "perch",
                    "get_instrument_executions",
                    null,
                    null,
                    "DITTOE execution-context test lookup",
                    "jsonb");
            getRegistry().registerDefinition(executionLookup);
            for (String method : List.of(
                    "get_job_by_name", "get_task_by_name", "start_job", "start_task", "end_job", "end_task")) {
                getRegistry().registerDefinition(ServiceCallDefinition.fromDb(
                        "perch.telemetry." + method,
                        "EveryArrow",
                        "perch",
                        method,
                        null,
                        null,
                        "DITTOE attempt recovery test fixture",
                        "jsonb"));
            }
        }

        @Override
        public ServiceCallResponse execute(ServiceCall call) {
            calls.add(call);
            JsonObject params = call.getParams();
            if (responses.containsKey(call.getType())) {
                return ServiceCallResponse.ok(call.getType(), responses.get(call.getType()), 0);
            }
            if ("dittoe_swarm.pipeline.fetch_and_lock_ready_pipelines".equals(call.getType())) {
                JsonObject emptyResult = new JsonObject();
                emptyResult.add("pipelines", new JsonArray());
                return ServiceCallResponse.ok(call.getType(), emptyResult, 0);
            }
            if ("dittoe_swarm.pipeline.get_pipeline_group_status".equals(call.getType())) {
                JsonObject statusResult = new JsonObject();
                statusResult.addProperty("status", "SUCCESSFUL");
                return ServiceCallResponse.ok(call.getType(), statusResult, 0);
            }
            if ("dittoe_swarm.pipeline.update_pipeline_status".equals(call.getType())) {
                JsonObject successResult = new JsonObject();
                successResult.addProperty("success", true);
                return ServiceCallResponse.ok(call.getType(), successResult, 0);
            }
            if ("perch.telemetry.get_instrument_executions".equals(call.getType())) {
                JsonObject result = new JsonObject();
                result.addProperty("instrument_unit_id", "group-unit-1");
                JsonObject custom = new JsonObject();
                custom.add("execution_context", new JsonObject());
                result.add("custom_json_object", custom);
                return ServiceCallResponse.ok(call.getType(), result, 0);
            }
            if ("perch.telemetry.get_job_by_name".equals(call.getType())) {
                JsonObject result = new JsonObject();
                result.addProperty("job_id", "job-1");
                return ServiceCallResponse.ok(call.getType(), result, 0);
            }
            if ("perch.telemetry.get_task_by_name".equals(call.getType())) {
                JsonObject result = new JsonObject();
                result.addProperty("task_id", "task-1");
                return ServiceCallResponse.ok(call.getType(), result, 0);
            }
            if ("perch.telemetry.start_job".equals(call.getType())) {
                JsonObject result = new JsonObject();
                result.addProperty("job_execution_id", "pipeline-exec-1");
                return ServiceCallResponse.ok(call.getType(), result, 0);
            }
            if ("perch.telemetry.start_task".equals(call.getType())) {
                JsonObject result = new JsonObject();
                result.addProperty("task_execution_id", "task-exec-1");
                return ServiceCallResponse.ok(call.getType(), result, 0);
            }
            String key = call.getType() + "|"
                    + (params.has("principal_id") && !params.get("principal_id").isJsonNull() ? params.get("principal_id").getAsString() : "") + "|"
                    + (params.has("console_id") && !params.get("console_id").isJsonNull() ? params.get("console_id").getAsString() : "");
            JsonObject body = responses.getOrDefault(key, new JsonObject());
            return ServiceCallResponse.ok(call.getType(), body, 0);
        }

        private JsonObject firstParams(String serviceType) {
            return callsOf(serviceType).get(0).getParams();
        }

        private List<ServiceCall> callsOf(String serviceType) {
            synchronized (calls) {
                return calls.stream()
                        .filter(call -> serviceType.equals(call.getType()))
                        .toList();
            }
        }

        @Override
        public EnginePluginContext getPluginContext() {
            return new EnginePluginContext() {
                @Override
                public String get(String key) {
                    return null;
                }

                @Override
                public String get(String key, String defaultValue) {
                    return defaultValue;
                }

                @Override
                public <T> T getService(Class<T> serviceType) {
                    if (serviceType == QueueProducer.class) {
                        return serviceType.cast(producer);
                    }
                    return null;
                }

                @Override
                public <T> void registerService(Class<T> type, T impl) {
                }
            };
        }
    }

    private static final class CapturingQueueProducer implements QueueProducer {
        private String destination;
        private byte[] body;

        @Override
        public void send(String destination, byte[] body, Map<String, String> attributes) {
            this.destination = destination;
            this.body = body;
        }

        private String body() {
            return new String(body, StandardCharsets.UTF_8);
        }

        @Override
        public void close() {
        }
    }
}
