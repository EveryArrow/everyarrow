package com.everyarrow.eventengine.plugins.foundry;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.EventManagerServiceIdentity;
import com.everyarrow.eventengine.spi.plugin.BackgroundPlugin;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import com.everyarrow.eventengine.plugins.foundry.processors.FoundryEventHandler;
import com.everyarrow.utilities.db.ConnectionPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * Foundry is handler-first; this lifecycle class provides operational health.
 */
public class FoundryPlugin implements BackgroundPlugin {

    public static final String PLUGIN_ID = "foundry-plugin";
    public static final String HEALTH_SERVICE_TYPE = "get_supported_servers_with_properties";
    private static final Logger logger = LoggerFactory.getLogger(FoundryPlugin.class);
    private volatile String registryRestoreError;

    @Override
    public void onStart(EnginePluginContext ctx) {
        Engine engine = ctx == null ? null : ctx.getService(Engine.class);
        if (engine == null) {
            registryRestoreError = "Engine is unavailable during Foundry startup";
            return;
        }

        try {
            ctx.registerService(com.everyarrow.eventengine.spi.services.DatabaseConnectionResolver.class,
                    new com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver(ctx::get));
            int restored = new FoundryEventHandler(engine).rehydrateActiveRegistries();
            registryRestoreError = null;
            logger.info("Restored {} persisted Foundry project registries", restored);
        } catch (Exception failure) {
            registryRestoreError = failure.getMessage();
            logger.error("Failed to restore persisted Foundry project registries", failure);
        }
    }

    @Override
    public void onStop() {
        // Nothing to stop.
    }

    @Override
    public PluginHealthResult health(EnginePluginContext ctx) {
        PluginHealthResult.Builder builder = PluginHealthResult.builder(PLUGIN_ID);
        Engine engine = ctx == null ? null : ctx.getService(Engine.class);
        if (engine == null) {
            builder.down("engine", "Foundry plugin requires Engine in plugin context");
            return builder.build();
        }

        builder.up("engine", "Engine is available");
        if (registryRestoreError == null) {
            builder.up("generated-registries", "Persisted Foundry project registries are loaded");
        } else {
            builder.down("generated-registries", registryRestoreError);
        }
        verifyReadOnlyBackendCall(builder);
        return builder.build();
    }

    private void verifyReadOnlyBackendCall(PluginHealthResult.Builder builder) {
        EventManagerServiceIdentity serviceIdentity = new EventManagerServiceIdentity();
        if (!serviceIdentity.isConfigured()) {
            builder.down("service-identity", EventManagerServiceIdentity.API_KEY_CONFIG + " is required");
            return;
        }

        try {
            verifySupportedServersReadable();
            builder.up("backend:" + HEALTH_SERVICE_TYPE, "Read-only Foundry backend call succeeded as Event Manager service worker");
        } catch (Exception e) {
            builder.down("backend:" + HEALTH_SERVICE_TYPE, e.getMessage());
        }
    }

    private void verifySupportedServersReadable() throws Exception {
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("select 1 from connector.supported_servers limit 1");
             ResultSet ignored = ps.executeQuery()) {
            // A fresh installation may legitimately have no configured servers.
            // Executing the query successfully is the backend-readiness proof.
        }
    }
}
