/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.perch;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.services.plugins.EnginePluginContextImpl;
import com.everyarrow.eventengine.core.services.runtime.EventManagerServiceIdentity;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.internal.plugins.perch.domain.PerchRegistryContract;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerchPlatformPluginTest {
    private static final String PARENT_EXECUTION_LOOKUP =
            "perch.telemetry.get_instrument_executions_by_parent_id";

    @Test
    void startRegistersPerchHookAndHealthUsesOnlyPerchInternalMetadata() throws Exception {
        String previousApiKey = System.getProperty(EventManagerServiceIdentity.API_KEY_CONFIG);
        String previousRuntimeEnv = System.getProperty("EA_PERCH_RUNTIME_ENV");
        System.setProperty(EventManagerServiceIdentity.API_KEY_CONFIG, "test-service-key");
        System.clearProperty("EA_PERCH_RUNTIME_ENV");
        try {
            CapturingEngine engine = new CapturingEngine();
            registerPerchServices(engine);
            EnginePluginContextImpl context = new EnginePluginContextImpl();
            context.registerService(Engine.class, engine);

            PerchPlatformPlugin plugin = new PerchPlatformPlugin();
            plugin.onPreStart(context);
            plugin.onStart(context);
            PluginHealthResult health = plugin.health(context);

            assertTrue(engine.getHookManager().hasHook(PerchHook.class));
            assertEquals(PluginHealthResult.Status.UP, health.getStatus());
            assertTrue(health.getChecks().stream().anyMatch(check -> "runtime-env".equals(check.getName())));
            assertFalse(health.getChecks().stream()
                            .anyMatch(check -> "config:EA_PERCH_RUNTIME_ENV".equals(check.getName())),
                    "Perch runtime labeling should be resolved by Event Manager, not required as plugin config");
            assertEquals(Boolean.TRUE, engine.capturedCall.getMetadata(PerchHook.INTERNAL_PERCH_CALL_METADATA));
            assertFalse(Boolean.TRUE.equals(engine.capturedCall.getMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA)),
                    "Perch health must not grant SecurityHook's internal-call bypass");
        } finally {
            restoreProperty(EventManagerServiceIdentity.API_KEY_CONFIG, previousApiKey);
            restoreProperty("EA_PERCH_RUNTIME_ENV", previousRuntimeEnv);
        }
    }

    @Test
    void parentExecutionLookupIsRegisteredAndRequiredForHealth() throws Exception {
        assertTrue(PerchRegistryContract.LIFECYCLE_SERVICE_TYPES.contains(PARENT_EXECUTION_LOOKUP));

        JsonObject registry = readResource("META-INF/everyarrow/perch/perch.json");
        assertTrue(registry.getAsJsonArray("services").asList().stream()
                .map(JsonElement::getAsJsonObject)
                .anyMatch(service -> PARENT_EXECUTION_LOOKUP.equals(service.get("serviceType").getAsString())));

        JsonObject manifest = readResource("META-INF/everyarrow/plugin.json");
        assertTrue(manifest.getAsJsonObject("plugin")
                .getAsJsonObject("health")
                .getAsJsonArray("requiredServices")
                .asList()
                .stream()
                .anyMatch(service -> PARENT_EXECUTION_LOOKUP.equals(service.getAsString())));
    }

    @Test
    void projectOperationsServicesAreRegistered() throws Exception {
        JsonObject registry = readResource("META-INF/everyarrow/perch/perch.json");
        var serviceTypes = registry.getAsJsonArray("services").asList().stream()
                .map(JsonElement::getAsJsonObject)
                .map(service -> service.get("serviceType").getAsString())
                .collect(java.util.stream.Collectors.toSet());

        assertTrue(serviceTypes.contains("perch.telemetry.get_project_runs"));
        assertTrue(serviceTypes.contains("perch.telemetry.get_project_logs"));
        assertTrue(serviceTypes.contains("perch.telemetry.get_project_metrics"));
        assertTrue(serviceTypes.contains("perch.telemetry.get_operations_hierarchy"));
    }

    private static JsonObject readResource(String path) throws Exception {
        try (var stream = PerchPlatformPluginTest.class.getClassLoader().getResourceAsStream(path)) {
            assertTrue(stream != null, "Missing classpath resource " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void registerPerchServices(Engine engine) {
        for (String serviceType : PerchRegistryContract.LIFECYCLE_SERVICE_TYPES) {
            registerPerchDefinition(engine, serviceType);
        }
        registerPerchDefinition(engine, PerchRegistryContract.HEALTH_SERVICE_TYPE);
    }

    private static void registerPerchDefinition(Engine engine, String serviceType) {
        String[] parts = serviceType.split("\\.");
        ServiceCallDefinition def = ServiceCallDefinition.fromDb(
                serviceType,
                parts[0],
                parts[1],
                parts[2],
                null,
                null,
                "test",
                "json");
        engine.getRegistry().registerDefinition(def);
    }

    private static void restoreProperty(String key, String previousValue) {
        if (previousValue == null) {
            System.clearProperty(key);
            return;
        }
        System.setProperty(key, previousValue);
    }

    private static final class CapturingEngine extends Engine {
        private ServiceCall capturedCall;

        private CapturingEngine() throws Exception {
            super(Files.createTempDirectory("ea-perch-platform-test").toFile());
        }

        @Override
        public ServiceCallResponse execute(ServiceCall call) {
            this.capturedCall = call;
            JsonObject body = new JsonObject();
            body.addProperty("ok", true);
            return ServiceCallResponse.ok(call.getType(), body, 0L);
        }
    }
}
