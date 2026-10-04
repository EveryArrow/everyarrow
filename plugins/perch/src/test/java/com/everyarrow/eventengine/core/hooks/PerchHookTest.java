package com.everyarrow.eventengine.internal.plugins.perch;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.PerchRuntimeMetadata;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerchHookTest {

    @Test
    void installationRecoveryIsNotTrackedBeforeItsHandlerIsResolved() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "event_manager.api.installation_import",
                "com.everyarrow.eventengine.core.services.installation.InstallationAuthorizationHandler");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");
        ServiceCall call = serviceCall("event_manager.api.installation_import");
        call.getParams().addProperty("authorizationToken", "must-not-be-recorded");

        hook.beforeHandlerResolution(call);

        assertTrue(client.methodNames().isEmpty());
    }

    @Test
    void externalEntryCallIsRecordedAsCustomerWorkload() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");
        ServiceCall call = serviceCall("demo.processor.run");
        call.setSource(ServiceCallSource.REST);

        hook.beforeHandlerResolution(call);

        assertEquals(PerchHook.CUSTOMER_WORKLOAD,
                client.call("start_group").params().get("traffic_classification").getAsString());
        assertEquals(PerchHook.CUSTOMER_WORKLOAD,
                client.call("start_job").params().get("traffic_classification").getAsString());
    }

    @Test
    void internalTransportAloneDoesNotClassifyPurposeAsPlatformInternal() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");
        ServiceCall call = serviceCall("demo.processor.run");
        call.setSource(ServiceCallSource.INTERNAL);

        hook.beforeHandlerResolution(call);

        assertEquals(PerchHook.UNCLASSIFIED,
                client.call("start_job").params().get("traffic_classification").getAsString());
    }

    @Test
    void trustedMetadataCanClassifyPlatformInternalWork() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");
        ServiceCall call = serviceCall("demo.processor.run");
        call.setSource(ServiceCallSource.INTERNAL);
        call.putMetadata(PerchHook.TRAFFIC_CLASSIFICATION_METADATA, PerchHook.PLATFORM_INTERNAL);

        hook.beforeHandlerResolution(call);

        assertEquals(PerchHook.PLATFORM_INTERNAL,
                client.call("start_job").params().get("traffic_classification").getAsString());
    }

    @Test
    void trustedMetadataCanPreserveCustomerClassificationAcrossInternalCalls() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");
        ServiceCall call = serviceCall("demo.processor.run");
        call.setSource(ServiceCallSource.INTERNAL);
        call.putMetadata(PerchHook.TRAFFIC_CLASSIFICATION_METADATA, PerchHook.CUSTOMER_WORKLOAD);

        hook.beforeHandlerResolution(call);

        assertEquals(PerchHook.CUSTOMER_WORKLOAD,
                client.call("start_job").params().get("traffic_classification").getAsString());
    }

    @Test
    void missingOrInvalidProvenanceRemainsVisibleAsUnclassified() {
        ServiceCall call = serviceCall("demo.processor.run");
        call.setSource(null);
        assertEquals(PerchHook.UNCLASSIFIED, PerchHook.trafficClassification(call));

        call.putMetadata(PerchHook.TRAFFIC_CLASSIFICATION_METADATA, "caller_supplied_unknown");
        assertEquals(PerchHook.UNCLASSIFIED, PerchHook.trafficClassification(call));
    }

    @Test
    void metadataHealthAndReadinessCallsAreNotTracked() throws Exception {
        Engine engine = new Engine();
        registerDefinitionWithoutPerchMetadata(
                engine,
                "healthCheck",
                "com.everyarrow.eventengine.core.services.metadata.HealthCheckHandler",
                "execute");
        registerDefinitionWithoutPerchMetadata(
                engine,
                "readyCheck",
                "com.everyarrow.eventengine.core.services.metadata.ReadyCheckHandler",
                "publicReady");
        registerDefinitionWithoutPerchMetadata(
                engine,
                "readyDetails",
                "com.everyarrow.eventengine.core.services.metadata.ReadyCheckHandler",
                "detailedReady");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        hook.beforeHandlerResolution(serviceCall("healthCheck"));
        hook.beforeHandlerResolution(serviceCall("readyCheck"));
        hook.beforeHandlerResolution(serviceCall("readyDetails"));

        assertTrue(client.methodNames().isEmpty());
    }

    @Test
    void processorWithoutGroupExecutionStartsGroupAndJob() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.processor.run");
        JsonObject result = new JsonObject();

        hook.beforeHandlerResolution(call);
        hook.after(call, result);

        assertEquals(List.of(
                "get_group_by_name",
                "create_group",
                "start_group",
                "get_job_by_name",
                "create_job",
                "start_job",
                "end_job",
                "end_group"), client.methodNames());
        assertEquals("group-exec-1", call.getMetadata(PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID));
        assertEquals("job-exec-1", call.getMetadata(PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID));
        assertEquals("group-exec-1", client.call("start_job").params().get("parent_id").getAsString());
        assertTrue(result.has("perch"));
    }

    @Test
    void existingProcessorUnitsSynchronizeCurrentComponentMetadata() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient("group-unit-existing", "job-unit-existing");
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        hook.beforeHandlerResolution(serviceCall("demo.processor.run"));

        assertFalse(client.call("get_group_by_name").params().has("system_name"));
        assertEquals("Tests", client.call("update_group").params().get("system_name").getAsString());
        assertEquals("group-unit-existing", client.call("update_group").params().get("group_id").getAsString());
        assertEquals("Tests", client.call("update_job").params().get("system_name").getAsString());
        assertEquals("job-unit-existing", client.call("update_job").params().get("job_id").getAsString());
    }

    @Test
    void unitEnvironmentAndExecutionDeploymentRemainDistinct() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "local", () -> "Andy Local");

        hook.beforeHandlerResolution(serviceCall("demo.processor.run"));

        assertEquals("local", client.call("get_group_by_name").params().get("environment").getAsString());
        assertEquals("local", client.call("create_group").params().get("environment").getAsString());
        assertEquals("local", client.call("create_job").params().get("environment").getAsString());
        assertEquals("Andy Local", client.call("start_group").params().get("runtime_env").getAsString());
        assertEquals("Andy Local", client.call("start_job").params().get("runtime_env").getAsString());
    }

    @Test
    void processorWithExistingGroupExecutionAttachesAndStartsOnlyJob() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.processor.run");
        call.putMetadata(PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID, "group-exec-existing");

        hook.beforeHandlerResolution(call);
        hook.after(call, new JsonObject());

        assertFalse(client.methodNames().contains("start_group"));
        assertFalse(client.methodNames().contains("end_group"));
        assertTrue(client.methodNames().contains("get_instrument_executions"));
        assertEquals("group-exec-existing", client.call("start_job").params().get("parent_id").getAsString());
        assertEquals("job-exec-1", call.getMetadata(PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID));
    }

    @Test
    void actionWithExistingJobExecutionStartsTaskUnderJob() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.action.run",
                "com.everyarrow.eventengine.plugins.demo.actions.DemoAction");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.action.run");
        call.putMetadata(PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID, "job-exec-existing");

        hook.beforeHandlerResolution(call);
        hook.after(call, new JsonObject());

        assertEquals(List.of(
                "get_instrument_executions",
                "get_task_by_name",
                "create_task",
                "start_task",
                "end_task"), client.methodNames());
        assertEquals("job-exec-existing", client.call("start_task").params().get("parent_id").getAsString());
        assertEquals("task-exec-1", call.getMetadata(PerchRuntimeMetadata.TASK_EXECUTION_INSTANCE_ID));
    }

    @Test
    void actionWithoutJobExecutionStartsStandaloneJob() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.action.run",
                "com.everyarrow.eventengine.plugins.demo.actions.DemoAction");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.action.run");
        call.putMetadata(PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID, "ignored-group-exec");

        hook.beforeHandlerResolution(call);
        hook.after(call, new JsonObject());

        assertEquals(List.of("get_job_by_name", "create_job", "start_job", "end_job"), client.methodNames());
        assertTrue(client.call("start_job").params().get("parent_id").isJsonNull());
        assertEquals("job-exec-1", call.getMetadata(PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID));
    }

    @Test
    void serviceCallWithoutPerchMetadataStartsJobNamedForClassAndMethod() throws Exception {
        Engine engine = new Engine();
        registerDefinitionWithoutPerchMetadata(
                engine,
                "demo.customer.sync",
                "com.everyarrow.eventengine.plugins.demo.CustomerSyncHandler",
                "syncCustomer");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.customer.sync");

        hook.beforeHandlerResolution(call);
        hook.after(call, new JsonObject());

        String expectedJobName = "com.everyarrow.eventengine.plugins.demo.CustomerSyncHandler#syncCustomer";
        assertEquals(List.of("get_job_by_name", "create_job", "start_job", "end_job"), client.methodNames());
        assertEquals(expectedJobName, client.call("get_job_by_name").params().get("job_name").getAsString());
        assertEquals(expectedJobName, client.call("create_job").params().get("name").getAsString());

        JsonObject customJson = JsonParser.parseString(
                        client.call("start_job").params().get("custom_json_object").getAsString())
                .getAsJsonObject();
        assertEquals("demo.customer.sync", customJson.get("serviceType").getAsString());
        assertEquals("service_call", customJson.get("role").getAsString());
        assertEquals("com.everyarrow.eventengine.plugins.demo.CustomerSyncHandler",
                customJson.get("className").getAsString());
        assertEquals("syncCustomer", customJson.get("methodName").getAsString());
        assertEquals(
                PerchHook.EVENT_ENGINE_APPLICATION_NAME,
                client.call("create_job").params().get("application_name").getAsString());
        assertEquals(
                PerchHook.EVERYARROW_SYSTEM_NAME,
                client.call("create_job").params().get("system_name").getAsString());
    }

    @Test
    void dittoePluginDefaultsToDittoeApplicationWithinEveryArrowSystem() throws Exception {
        Engine engine = new Engine();
        ServiceCallDefinition def = new ServiceCallDefinition();
        def.setServiceType("swarm.provision.launch_group");
        def.setHandlerClass("com.everyarrow.eventengine.plugins.swarm.processors.SwarmProvisioningProcessor");
        def.setClassName(def.getHandlerClass());
        def.setSource("plugin:dittoe-swarm-controller");
        def.annotations = new ServiceCallDefinition.Annotations();
        def.annotations.call = new ServiceCallDefinition.CallMeta();
        def.annotations.call.applicationKey = "dittoe-swarm-controller";
        engine.getRegistry().registerDefinition(def);
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        hook.beforeHandlerResolution(serviceCall("swarm.provision.launch_group"));

        assertEquals(
                PerchHook.DITTOE_APPLICATION_NAME,
                client.call("create_group").params().get("application_name").getAsString());
        assertEquals(
                PerchHook.EVERYARROW_SYSTEM_NAME,
                client.call("create_group").params().get("system_name").getAsString());
    }

    @Test
    void failureEndsOnlyStartedExecutionsWithException() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.action.run",
                "com.everyarrow.eventengine.plugins.demo.actions.DemoAction");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.action.run");
        hook.beforeHandlerResolution(call);
        hook.onException(call, new IllegalStateException("boom"));

        assertEquals("boom", client.call("end_job").params().get("exception").getAsString());
    }

    @Test
    void resolvedSecurityIdentitySuppliesCustomerOnlyInsideLifecycleCalls() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = new ServiceCall();
        call.setType("demo.processor.run");
        call.setParams(new JsonObject());
        SecurityContext securityContext = new SecurityContext();
        securityContext.setCredentialType(SecurityContext.CredentialType.API_KEY);
        securityContext.setAuthenticated(true);
        securityContext.setPrincipalId("resolved-principal-1");
        securityContext.setCustomerId("resolved-customer-1");
        call.setSecurityContext(securityContext);

        hook.beforeHandlerResolution(call);

        assertEquals("resolved-customer-1", client.call("create_group").params().get("customer_id").getAsString());
        JsonObject customJson = JsonParser.parseString(
                        client.call("start_group").params().get("custom_json_object").getAsString())
                .getAsJsonObject();
        assertEquals("resolved-principal-1", customJson.getAsJsonObject("actor").get("principal_id").getAsString());
        assertEquals("resolved-customer-1", customJson.getAsJsonObject("actor").get("customer_id").getAsString());
    }

    @Test
    void requestCustomerIdSuppliesLifecycleCustomerWhenSecurityContextIsEmpty() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.processor.run");
        call.getParams().addProperty("customer_id", "request-customer-1");

        hook.beforeHandlerResolution(call);

        assertEquals("request-customer-1", client.call("create_group").params().get("customer_id").getAsString());
    }

    @Test
    void projectIdFromRequestIsPropagatedToEveryStartedExecution() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.processor.run",
                "com.everyarrow.eventengine.plugins.demo.processors.DemoProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.processor.run");
        call.getParams().addProperty("project_id", "project-1");

        hook.beforeHandlerResolution(call);

        assertEquals("project-1", client.call("start_group").params().get("project_id").getAsString());
        assertEquals("project-1", client.call("start_job").params().get("project_id").getAsString());
    }

    @Test
    void trustedProjectMetadataIsSupportedAndConflictsFailClosed() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "demo.action.run",
                "com.everyarrow.eventengine.plugins.demo.actions.DemoAction");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall metadataCall = serviceCall("demo.action.run");
        metadataCall.putMetadata(PerchHook.PROJECT_ID_METADATA, "project-1");
        hook.beforeHandlerResolution(metadataCall);
        assertEquals("project-1", client.call("start_job").params().get("project_id").getAsString());

        ServiceCall conflictingCall = serviceCall("demo.action.run");
        conflictingCall.putMetadata(PerchHook.PROJECT_ID_METADATA, "project-1");
        conflictingCall.getParams().addProperty("project_id", "project-2");
        assertThrows(IllegalArgumentException.class, () -> hook.beforeHandlerResolution(conflictingCall));
    }

    @Test
    void internalPerchCallIsNotTracked() throws Exception {
        Engine engine = new Engine();
        registerPerchDefinition(engine, "perch.telemetry.start_job",
                "com.everyarrow.eventengine.plugins.perch.processors.PerchProcessor");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("perch.telemetry.start_job");
        call.putMetadata(PerchHook.INTERNAL_PERCH_CALL_METADATA, true);

        hook.beforeHandlerResolution(call);

        assertTrue(client.methodNames().isEmpty());
    }

    @Test
    void securitySelfResolutionCallsAreNotTracked() throws Exception {
        Engine engine = new Engine();
        registerDefinitionWithoutPerchMetadata(
                engine,
                SecurityServiceContract.RESOLVE_PRINCIPAL,
                "com.everyarrow.eventengine.internal.plugins.security.domain.SecurityUserRoleService",
                "resolvePrincipal");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall(SecurityServiceContract.RESOLVE_PRINCIPAL);

        hook.beforeHandlerResolution(call);

        assertTrue(client.methodNames().isEmpty());
    }

    @Test
    void securityInfrastructureCallsAreNotTracked() throws Exception {
        Engine engine = new Engine();
        for (String serviceType : new String[]{
                SecurityServiceContract.API_KEY_CREATE,
                SecurityServiceContract.API_KEY_LIST_BY_PRINCIPAL,
                SecurityServiceContract.API_KEY_SELECT_BY_HASH,
                SecurityServiceContract.API_KEY_DELETE,
                SecurityServiceContract.AUTHORIZE_SERVICE_CALL,
                SecurityServiceContract.CHECK_EVERYARROW_ADMIN_ACCESS,
                SecurityServiceContract.CHECK_API_KEY_ACCESS,
                SecurityServiceContract.CHECK_USER_ACCESS,
                SecurityServiceContract.CACHE_INVALIDATE
        }) {
            registerDefinitionWithoutPerchMetadata(
                    engine,
                    serviceType,
                    "com.everyarrow.eventengine.internal.plugins.security.processors.SecurityApiKeyProcessor",
                    "process");
        }
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.API_KEY_CREATE));
        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.API_KEY_LIST_BY_PRINCIPAL));
        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.API_KEY_SELECT_BY_HASH));
        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.API_KEY_DELETE));
        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.AUTHORIZE_SERVICE_CALL));
        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.CHECK_EVERYARROW_ADMIN_ACCESS));
        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.CHECK_API_KEY_ACCESS));
        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.CHECK_USER_ACCESS));
        hook.beforeHandlerResolution(serviceCall(SecurityServiceContract.CACHE_INVALIDATE));

        assertTrue(client.methodNames().isEmpty());
    }

    @Test
    void consoleDispatchCallsAreNotTracked() throws Exception {
        Engine engine = new Engine();
        registerDefinitionWithoutPerchMetadata(
                engine,
                "console_query_dispatch",
                "com.everyarrow.eventengine.plugins.console.processors.ConsoleDispatchHandler",
                "process");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("console_query_dispatch");

        hook.beforeHandlerResolution(call);

        assertTrue(client.methodNames().isEmpty());
    }

    @Test
    void foundryDispatchCallsAreNotTracked() throws Exception {
        Engine engine = new Engine();
        registerDefinitionWithoutPerchMetadata(
                engine,
                "foundry_query_dispatch",
                "com.everyarrow.eventengine.plugins.foundry.processors.FoundryQueryHandler",
                "process");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("foundry_query_dispatch");

        hook.beforeHandlerResolution(call);

        assertTrue(client.methodNames().isEmpty());
    }

    @Test
    void foundryServiceCallsAreTrackedAsEventManagerWebServices() throws Exception {
        Engine engine = new Engine();
        ServiceCallDefinition definition = new ServiceCallDefinition();
        definition.setServiceType("foundry.generated.customer.select");
        definition.setHandlerClass("com.everyarrow.eventengine.plugins.foundry.processors.FoundryQueryHandler");
        definition.setClassName("com.everyarrow.eventengine.plugins.foundry.processors.FoundryQueryHandler");
        definition.setTargetMethodName("process");
        definition.setSource("plugin:foundry-plugin");
        definition.annotations = new ServiceCallDefinition.Annotations();
        engine.getRegistry().registerDefinition(definition);
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        hook.beforeHandlerResolution(serviceCall("foundry.generated.customer.select"));

        assertEquals(List.of(
                "get_group_by_name", "create_group", "start_group",
                "get_job_by_name", "create_job", "start_job"
        ), client.methodNames());
        assertEquals("Event Engine", client.call("create_job").params().get("application_name").getAsString());
        assertEquals("EveryArrow", client.call("create_job").params().get("system_name").getAsString());
    }

    @Test
    void publicDemoWebhookCallIsNotTracked() throws Exception {
        Engine engine = new Engine();
        registerDefinitionWithoutPerchMetadata(
                engine,
                "demo.webhook.event",
                "com.everyarrow.eventengine.plugins.demo.DemoWebhookPluginHandler",
                "handleEvent");
        CapturingPerchClient client = new CapturingPerchClient();
        PerchHook hook = new PerchHook(engine, client, () -> "dev");

        ServiceCall call = serviceCall("demo.webhook.event");

        hook.beforeHandlerResolution(call);

        assertTrue(client.methodNames().isEmpty());
    }

    @Test
    void runtimeEnvironmentUsesJvmSystemProperty() {
        String original = System.getProperty("EA_PERCH_RUNTIME_ENV");
        try {
            System.setProperty("EA_PERCH_RUNTIME_ENV", "dev");

            assertEquals("dev", PerchHook.runtimeEnvironment());
        } finally {
            restoreProperty("EA_PERCH_RUNTIME_ENV", original);
        }
    }

    @Test
    void runtimeEnvironmentUsesEventManagerEnvironmentFallback() {
        String originalPerch = System.getProperty("EA_PERCH_RUNTIME_ENV");
        String originalEventManager = System.getProperty("EA_ENVIRONMENT");
        try {
            System.clearProperty("EA_PERCH_RUNTIME_ENV");
            System.setProperty("EA_ENVIRONMENT", "dev_int");

            assertEquals("dev_int", PerchHook.runtimeEnvironment());
        } finally {
            restoreProperty("EA_PERCH_RUNTIME_ENV", originalPerch);
            restoreProperty("EA_ENVIRONMENT", originalEventManager);
        }
    }

    private void restoreProperty(String key, String originalValue) {
        if (originalValue == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, originalValue);
        }
    }

    private ServiceCall serviceCall(String serviceType) {
        ServiceCall call = new ServiceCall();
        call.setType(serviceType);
        call.setParams(new JsonObject());
        return call;
    }

    private void registerPerchDefinition(Engine engine, String serviceType, String handlerClass) {
        ServiceCallDefinition def = new ServiceCallDefinition();
        def.setServiceType(serviceType);
        def.setHandlerClass(handlerClass);
        def.setClassName(handlerClass);
        def.setSource("plugin:demo");
        def.annotations = new ServiceCallDefinition.Annotations();
        def.annotations.call = new ServiceCallDefinition.CallMeta();
        def.annotations.call.applicationKey = "DEMO";
        def.annotations.perch = new ServiceCallDefinition.PerchMeta();
        def.annotations.perch.applicationName = "Demo";
        def.annotations.perch.systemName = "Tests";
        def.annotations.perch.description = "Test callable";
        engine.getRegistry().registerDefinition(def);
    }

    private void registerDefinitionWithoutPerchMetadata(Engine engine,
                                                        String serviceType,
                                                        String handlerClass,
                                                        String methodName) {
        ServiceCallDefinition def = new ServiceCallDefinition();
        def.setServiceType(serviceType);
        def.setHandlerClass(handlerClass);
        def.setClassName(handlerClass);
        def.setTargetMethodName(methodName);
        def.setSource("plugin:demo");
        def.annotations = new ServiceCallDefinition.Annotations();
        engine.getRegistry().registerDefinition(def);
    }

    private static final class CapturingPerchClient implements PerchHook.PerchRegistryClient {
        private final List<Call> calls = new ArrayList<>();
        private final String existingGroupId;
        private final String existingJobId;

        private CapturingPerchClient() {
            this(null, null);
        }

        private CapturingPerchClient(String existingGroupId, String existingJobId) {
            this.existingGroupId = existingGroupId;
            this.existingJobId = existingJobId;
        }

        @Override
        public JsonElement execute(ServiceCall parentCall, String methodName, JsonObject params) {
            calls.add(new Call(methodName, params == null ? new JsonObject() : params.deepCopy()));
            return switch (methodName) {
                case "get_group_by_name" -> existingGroupId == null
                        ? new JsonObject()
                        : object("group_id", existingGroupId);
                case "get_job_by_name" -> existingJobId == null
                        ? new JsonObject()
                        : object("job_id", existingJobId);
                case "get_task_by_name" -> new JsonObject();
                case "create_group" -> object("group_id", "group-unit-1");
                case "update_group", "update_job" -> object("success", true);
                case "start_group" -> object("group_execution_id", "group-exec-1");
                case "create_job" -> object("job_id", "job-unit-1");
                case "start_job" -> object("job_execution_id", "job-exec-1");
                case "create_task" -> object("task_id", "task-unit-1");
                case "start_task" -> object("task_execution_id", "task-exec-1");
                case "get_instrument_executions" -> executions();
                case "end_group", "end_job", "end_task" -> object("success", true);
                default -> new JsonObject();
            };
        }

        private List<String> methodNames() {
            return calls.stream().map(Call::methodName).toList();
        }

        private Call call(String methodName) {
            return calls.stream()
                    .filter(call -> call.methodName().equals(methodName))
                    .findFirst()
                    .orElseThrow();
        }

        private JsonArray executions() {
            JsonArray executions = new JsonArray();
            JsonObject execution = new JsonObject();
            execution.addProperty("instrument_unit_id", "existing-unit-1");
            executions.add(execution);
            return executions;
        }

        private JsonObject object(String key, String value) {
            JsonObject result = new JsonObject();
            result.addProperty(key, value);
            return result;
        }

        private JsonObject object(String key, boolean value) {
            JsonObject result = new JsonObject();
            result.addProperty(key, value);
            return result;
        }
    }

    private record Call(String methodName, JsonObject params) {
    }
}
