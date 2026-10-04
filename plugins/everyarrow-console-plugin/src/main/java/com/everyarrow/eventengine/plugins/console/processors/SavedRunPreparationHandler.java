package com.everyarrow.eventengine.plugins.console.processors;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.console.domain.SavedRunPreparation;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.google.gson.JsonObject;

/** Internal launch gate; request bodies cannot supply their own connections to this service. */
public final class SavedRunPreparationHandler implements ServiceCallHandler {
    @Override
    public JsonObject execute(ServiceCall call) {
        if (call == null || call.getSource() != ServiceCallSource.INTERNAL
                || !Boolean.TRUE.equals(call.getMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA))) {
            throw new SecurityAccessDeniedException("Saved connection validation requires a trusted internal call.");
        }
        JsonObject params = call.getParams();
        if (params == null || !params.has("pipelineMetadataList")
                || !params.get("pipelineMetadataList").isJsonArray()
                || params.getAsJsonArray("pipelineMetadataList").isEmpty()) {
            throw new IllegalArgumentException("Cannot start orchestration: saved pipeline metadata is missing.");
        }
        JsonObject result = new JsonObject();
        try {
            new SavedRunPreparation().prepare(params.getAsJsonArray("pipelineMetadataList"));
        } catch (IllegalArgumentException exception) {
            result.addProperty("success", false);
            result.addProperty("error", exception.getMessage());
            return result;
        }
        result.addProperty("success", true);
        return result;
    }

    @Override
    public JsonObject execute(JsonObject params, String type, String source) {
        throw new SecurityAccessDeniedException("Saved connection validation requires a trusted internal call.");
    }
}
