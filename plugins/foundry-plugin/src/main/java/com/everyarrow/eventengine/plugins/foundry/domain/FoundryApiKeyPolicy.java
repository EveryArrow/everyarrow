package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonObject;

public final class FoundryApiKeyPolicy {
    private FoundryApiKeyPolicy() {
    }

    public static JsonObject buildCreateParams(JsonObject requestedParams, String foundryConsoleId) {
        if (foundryConsoleId == null || foundryConsoleId.isBlank()) {
            throw new IllegalStateException("FOUNDRY_CONSOLE_ID is required to create Foundry API keys");
        }

        JsonObject params = requestedParams == null ? new JsonObject() : requestedParams.deepCopy();
        params.remove("key");
        params.remove("api_key");
        params.remove("hash");
        params.remove("key_hash");
        params.remove("key_prefix");
        params.addProperty("console_id", foundryConsoleId.trim());
        return params;
    }
}
