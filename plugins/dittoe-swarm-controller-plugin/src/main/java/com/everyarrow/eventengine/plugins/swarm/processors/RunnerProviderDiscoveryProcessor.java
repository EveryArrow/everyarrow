package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.eventengine.plugins.swarm.domain.RunnerExecutionContext;
import com.google.gson.JsonObject;

/** Returns the runner adapters that are configured for this Event Manager. */
public final class RunnerProviderDiscoveryProcessor implements ServiceCallHandler {

    public RunnerProviderDiscoveryProcessor(Engine engine) {
        if (engine == null) {
            throw new IllegalArgumentException("Engine must not be null");
        }
    }

    @Override
    public JsonObject execute(JsonObject params, String type, String source) {
        JsonObject response = new JsonObject();
        response.add("providers", RunnerExecutionContext.configuredProviders(Environment.getInstance()));
        return response;
    }
}
