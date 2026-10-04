/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.perch;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.config.EventManagerOperatingMode;
import com.everyarrow.eventengine.core.services.runtime.EventManagerServiceIdentity;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.internal.plugins.perch.domain.PerchRegistryContract;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.eventengine.spi.plugin.BackgroundPlugin;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonObject;

/**
 * Internal platform plugin that attaches Perch lifecycle tracking when staged.
 */
public class PerchPlatformPlugin implements BackgroundPlugin {

    private static final String LOCAL_HEALTH_SKIP_CONFIG = "EA_LOCAL_DEV_SKIP_PLATFORM_HEALTHCHECKS";

    @Override
    public void onPreStart(EnginePluginContext ctx) {
        Engine engine = ctx == null ? null : ctx.getService(Engine.class);
        if (engine == null) {
            throw new IllegalStateException("Perch platform plugin requires Engine in plugin context");
        }

        if (!engine.getHookManager().hasHook(PerchHook.class)) {
            engine.getHookManager().register(new PerchHook(engine));
        }
    }

    @Override
    public void onStart(EnginePluginContext ctx) {
        // Hook registration is completed during pre-start, before adapters.
    }

    @Override
    public PluginHealthResult health(EnginePluginContext ctx) {
        PluginHealthResult.Builder builder = PluginHealthResult.builder("perch");

        Engine engine = ctx == null ? null : ctx.getService(Engine.class);
        if (engine == null) {
            builder.down("engine", "Engine is unavailable");
        } else {
            builder.up("engine", "Engine is available");
            if (engine.getHookManager().hasHook(PerchHook.class)) {
                builder.up("perch-hook", "PerchHook is registered");
            } else {
                attemptHookRegistration(engine);
                if (engine.getHookManager().hasHook(PerchHook.class)) {
                    builder.up("perch-hook", "PerchHook was registered during health check");
                } else if (skipBackendHealthForLocalDev()) {
                    builder.up("perch-hook", "Skipped missing PerchHook in local dev override mode");
                } else {
                    builder.down("perch-hook", "PerchHook is not registered");
                }
            }

            for (String serviceType : PerchRegistryContract.LIFECYCLE_SERVICE_TYPES) {
                if (engine.getRegistry().getDefinition(serviceType) == null) {
                    builder.down("service:" + serviceType, "Required Perch lifecycle service is missing");
                } else {
                    builder.up("service:" + serviceType, "Required Perch lifecycle service is registered");
                }
            }

            verifyReadOnlyBackendCall(engine, builder);
        }

        builder.up("runtime-env", "Perch runtime environment resolves to " + PerchHook.runtimeEnvironment());

        return builder.build();
    }

    private void verifyReadOnlyBackendCall(Engine engine, PluginHealthResult.Builder builder) {
        if (skipBackendHealthForLocalDev()) {
            builder.up("backend:" + serviceTypeSummary(),
                    "Skipped read-only Perch backend health in local dev override mode");
            return;
        }

        String serviceType = PerchRegistryContract.HEALTH_SERVICE_TYPE;
        if (engine.getRegistry().getDefinition(serviceType) == null) {
            builder.down("backend:" + serviceType, "Read-only Perch health service is missing");
            return;
        }

        EventManagerServiceIdentity serviceIdentity = new EventManagerServiceIdentity();
        if (!serviceIdentity.isConfigured()) {
            builder.down("service-identity", EventManagerServiceIdentity.API_KEY_CONFIG + " is required");
            return;
        }

        try {
            ServiceCall call = serviceIdentity.newServiceCall(engine);
            call.setType(serviceType);
            call.setParams(new JsonObject());
            call.putMetadata(PerchHook.INTERNAL_PERCH_CALL_METADATA, true);
            call.putMetadata(com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata.INSTALLATION_HEALTH_PROBE, true);
            ServiceCallResponse response = engine.execute(call);
            JsonObject body = response == null ? null : response.getBodyAsObject();
            if (body != null && body.has("error")) {
                builder.down("backend:" + serviceType, "Read-only Perch backend call failed");
                return;
            }
            builder.up("backend:" + serviceType, "Read-only Perch backend call succeeded as Event Manager service worker");
        } catch (Exception e) {
            builder.down("backend:" + serviceType, "Read-only Perch backend call failed");
        }
    }

    private void attemptHookRegistration(Engine engine) {
        if (engine == null || engine.getHookManager().hasHook(PerchHook.class)) {
            return;
        }
        try {
            engine.getHookManager().register(new PerchHook(engine));
        } catch (Exception ignored) {
            // Health will report the remaining state below.
        }
    }

    private boolean skipBackendHealthForLocalDev() {
        return EventManagerOperatingMode.fromEnvironment().isLocal()
                || Boolean.parseBoolean(Environment.getInstance().get(LOCAL_HEALTH_SKIP_CONFIG, "false"));
    }

    private String serviceTypeSummary() {
        return PerchRegistryContract.HEALTH_SERVICE_TYPE;
    }

    @Override
    public void onStop() {
        // No background resources in this cut.
    }
}
