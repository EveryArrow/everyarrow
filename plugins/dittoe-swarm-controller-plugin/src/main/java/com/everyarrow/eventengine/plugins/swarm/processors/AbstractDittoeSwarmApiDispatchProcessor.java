package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;

abstract class AbstractDittoeSwarmApiDispatchProcessor implements ServiceCallHandler {

    private final Engine engine;
    private final String dispatchKind;

    protected AbstractDittoeSwarmApiDispatchProcessor(Engine engine, String dispatchKind) {
        if (engine == null) {
            throw new IllegalArgumentException("Engine must not be null");
        }
        this.engine = engine;
        this.dispatchKind = dispatchKind;
    }

    @Override
    public JsonObject execute(JsonObject params, String type, String source) throws Exception {
        JsonObject envelope = params == null ? new JsonObject() : params.deepCopy();
        String targetType = extractTargetType(envelope);
        if (targetType == null || targetType.isBlank()) {
            return error("Missing request type in " + dispatchKind + " envelope");
        }

        // Dispatch to the console plugin's aggregate handler ("query" or "event").
        // The handler reads the "type" field from params and routes internally.
        ServiceCall call = new ServiceCall();
        call.setType(dispatchKind);
        call.setParams(envelope);

        ServiceCallResponse response = engine.execute(call);
        JsonObject body = response.getBody() == null ? new JsonObject() : response.getBody().getAsJsonObject().deepCopy();
        boolean success = !body.has("error");

        body.addProperty("success", success);
        body.addProperty("dispatch", dispatchKind);
        if (!body.has("serviceType")) {
            body.addProperty("serviceType", targetType);
        }
        if (!body.has("message")) {
            body.addProperty(
                    "message",
                    success
                            ? "Handled by Dittoe Swarm API Plugin"
                            : "Dittoe Swarm API Plugin failed to dispatch " + targetType
            );
        }

        return body;
    }

    private String extractTargetType(JsonObject envelope) {
        if (envelope.has("type") && envelope.get("type").isJsonPrimitive()) {
            return envelope.get("type").getAsString();
        }
        if (envelope.has("serviceType") && envelope.get("serviceType").isJsonPrimitive()) {
            return envelope.get("serviceType").getAsString();
        }
        return null;
    }

    private JsonObject extractTargetParams(JsonObject envelope) {
        JsonObject out = new JsonObject();
        if (envelope.has("params") && envelope.get("params").isJsonObject()) {
            out = envelope.getAsJsonObject("params").deepCopy();
        }

        for (Map.Entry<String, JsonElement> entry : envelope.entrySet()) {
            String key = entry.getKey();
            if ("type".equals(key) || "serviceType".equals(key) || "params".equals(key)) {
                continue;
            }
            if (!out.has(key)) {
                out.add(key, entry.getValue());
            }
        }

        return out;
    }

    private JsonObject error(String message) {
        JsonObject error = new JsonObject();
        error.addProperty("success", false);
        error.addProperty("dispatch", dispatchKind);
        error.addProperty("message", message);
        error.addProperty("error", message);
        return error;
    }
}
