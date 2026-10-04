package com.everyarrow.eventengine.spi.handler;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Base handler that prevents plugin failures from being returned as successful
 * ServiceCall results.
 */
public abstract class AbstractPluginServiceCallHandler implements ServiceCallHandler {

    @Override
    public final JsonElement execute(ServiceCall call) throws Exception {
        if (call == null) {
            throw new IllegalArgumentException("call is required");
        }
        try {
            JsonElement result = handle(call);
            call.getExecutionContext().throwIfFailureRecorded();
            return result;
        } catch (PluginExecutionException failure) {
            call.getExecutionContext().recordFailure(failure);
            throw failure;
        } catch (Exception failure) {
            PluginExecutionException wrapped = new PluginExecutionException(
                    "plugin.unhandled_failure",
                    failure.getMessage(),
                    true,
                    call.getExecutionContext().evidenceSnapshot(),
                    failure);
            call.getExecutionContext().recordFailure(wrapped);
            throw wrapped;
        }
    }

    @Override
    public final JsonElement execute(JsonObject params, String type, String source) throws Exception {
        ServiceCall call = new ServiceCall();
        call.setParams(params);
        call.setType(type);
        call.setSource(parseSource(source));
        return execute(call);
    }

    protected abstract JsonElement handle(ServiceCall call) throws Exception;

    private ServiceCallSource parseSource(String source) {
        if (source == null || source.isBlank()) {
            return ServiceCallSource.INTERNAL;
        }
        try {
            return ServiceCallSource.valueOf(source);
        } catch (IllegalArgumentException ignored) {
            return ServiceCallSource.INTERNAL;
        }
    }
}
