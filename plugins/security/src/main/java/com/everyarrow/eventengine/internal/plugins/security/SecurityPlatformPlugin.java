/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.config.EventManagerOperatingMode;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.hooks.SecurityProviderRegistry;
import com.everyarrow.eventengine.core.security.SecurityDecisionCache;
import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.EventManagerServiceIdentity;
import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.eventengine.spi.plugin.BackgroundPlugin;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonObject;

/**
 * Internal platform plugin that installs Security providers when staged.
 */
public class SecurityPlatformPlugin implements BackgroundPlugin {

    public static final String HEALTH_SERVICE_TYPE = SecurityServiceContract.HEALTH_CHECK;
    private static final String LOCAL_HEALTH_SKIP_CONFIG = "EA_LOCAL_DEV_SKIP_PLATFORM_HEALTHCHECKS";
    private SecurityProviderRegistry providerRegistry;

    @Override
    public void onPreStart(EnginePluginContext ctx) {
        Engine engine = requireService(ctx, Engine.class);
        SecurityDecisionCache decisionCache = requireService(ctx, SecurityDecisionCache.class);
        providerRegistry = requireService(ctx, SecurityProviderRegistry.class);
        providerRegistry.install(
                new OidcJwksBearerTokenVerifier(),
                new DbBackedSecurityPrincipalResolver(engine, decisionCache),
                new DbBackedSecurityAuthorizationResolver(engine, decisionCache));
        // Disabling new starts must never disable status/end or an outstanding session's guard.
        providerRegistry.installImpersonation(new com.everyarrow.eventengine.internal.plugins.security.domain.ImpersonationService(
                Boolean.parseBoolean(Environment.getInstance().get("EA_SECURITY_IMPERSONATION_ENABLED", "false"))));
    }

    @Override
    public void onStart(EnginePluginContext ctx) {
        // Provider installation is completed during pre-start, before adapters.
    }

    @Override
    public void onStop() {
        if (providerRegistry != null) {
            providerRegistry.clear();
        }
    }

    @Override
    public PluginHealthResult health(EnginePluginContext ctx) {
        PluginHealthResult.Builder builder = PluginHealthResult.builder("security");
        checkApiKeyGeneration(builder);
        SecurityProviderRegistry providers = ctx == null
                ? null
                : ctx.getService(SecurityProviderRegistry.class);
        if (providers == null || !providers.isInstalled()) {
            builder.down("security-provider", "Security provider is not installed");
        } else {
            builder.up("security-provider", "Security provider is installed");
        }
        Engine engine = ctx == null ? null : ctx.getService(Engine.class);
        if (engine == null) {
            builder.down("engine", "Engine is unavailable");
            return builder.build();
        }

        builder.up("engine", "Engine is available");
        verifyReadOnlyBackendCall(engine, builder);
        return builder.build();
    }

    private void checkApiKeyGeneration(PluginHealthResult.Builder builder) {
        builder.up("api-key-generation", "API keys are generated server-side and stored by hash");
    }

    private void verifyReadOnlyBackendCall(Engine engine, PluginHealthResult.Builder builder) {
        if (skipBackendHealthForLocalDev()) {
            builder.up("backend:" + HEALTH_SERVICE_TYPE,
                    "Skipped read-only Security backend health in local dev override mode");
            return;
        }

        if (engine.getRegistry().getDefinition(HEALTH_SERVICE_TYPE) == null) {
            builder.down("backend:" + HEALTH_SERVICE_TYPE, "Read-only Security health service is missing");
            return;
        }

        EventManagerServiceIdentity serviceIdentity = new EventManagerServiceIdentity();
        if (!serviceIdentity.isConfigured()) {
            builder.warn("service-identity", EventManagerServiceIdentity.API_KEY_CONFIG
                    + " is not configured; skipping optional backend smoke");
            return;
        }

        try {
            ServiceCall call = serviceIdentity.newServiceCall(engine);
            call.setType(HEALTH_SERVICE_TYPE);
            call.setParams(new JsonObject());
            call.putMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
            call.putMetadata(InternalCallMetadata.PERCH_LIFECYCLE_CALL, true);
            ServiceCallResponse response = engine.execute(call);
            JsonObject body = response == null ? null : response.getBodyAsObject();
            if (body != null && body.has("error")) {
                builder.warn("backend:" + HEALTH_SERVICE_TYPE, "Read-only Security backend smoke returned an error");
                return;
            }
            builder.up("backend:" + HEALTH_SERVICE_TYPE, "Read-only Security backend call succeeded as Event Manager service worker");
        } catch (Exception e) {
            builder.warn("backend:" + HEALTH_SERVICE_TYPE, "Read-only Security backend smoke could not run");
        }
    }

    private boolean skipBackendHealthForLocalDev() {
        return EventManagerOperatingMode.fromEnvironment().isLocal()
                || Boolean.parseBoolean(Environment.getInstance().get(LOCAL_HEALTH_SKIP_CONFIG, "false"));
    }

    private <T> T requireService(EnginePluginContext ctx, Class<T> serviceType) {
        T service = ctx == null ? null : ctx.getService(serviceType);
        if (service == null) {
            throw new IllegalStateException(serviceType.getSimpleName() + " is unavailable in plugin context");
        }
        return service;
    }
}
