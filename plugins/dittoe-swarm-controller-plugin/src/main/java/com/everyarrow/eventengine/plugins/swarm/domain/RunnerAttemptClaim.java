package com.everyarrow.eventengine.plugins.swarm.domain;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;

/** Bounded admission request. Tenant scope is supplied by the authenticated dispatcher. */
public final class RunnerAttemptClaim {
    private RunnerAttemptClaim() { }

    public static JsonObject parameters(JsonObject request) {
        JsonObject result = new JsonObject();
        for (String key : List.of("customer_id", "project_id", "group_id", "pipeline_id",
                "group_execution_id", "pipeline_execution_id")) {
            result.addProperty(key, UUID.fromString(required(request, key)).toString());
        }
        String provider = required(request, "instance_provider");
        if (!List.of("DOCKER", "EC2").contains(provider)) {
            throw new IllegalArgumentException("Unsupported runner claim provider");
        }
        result.addProperty("instance_provider", provider);
        String instance = required(request, "instance_id");
        if (instance.length() > 256) { throw new IllegalArgumentException("Invalid runner identity"); }
        result.addProperty("instance_id", instance);
        result.addProperty("claim_only", true);
        return result;
    }

    private static String required(JsonObject value, String key) {
        if (value == null || !value.has(key) || !value.get(key).isJsonPrimitive()
                || !value.get(key).getAsJsonPrimitive().isString() || value.get(key).getAsString().isBlank()) {
            throw new IllegalArgumentException("Missing runner claim identity: " + key);
        }
        return value.get(key).getAsString();
    }
}
