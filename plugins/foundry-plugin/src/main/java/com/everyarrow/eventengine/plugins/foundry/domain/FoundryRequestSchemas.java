package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** Shared registry access for Foundry request schemas. */
public final class FoundryRequestSchemas {
    public static final String REGISTRY_PROPERTY = "requestSchema";

    private FoundryRequestSchemas() {
    }

    public static Map<String, JsonObject> extract(JsonArray registry) {
        Map<String, JsonObject> schemas = new LinkedHashMap<>();
        for (JsonElement element : registry) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject entry = element.getAsJsonObject();
            if (!entry.has("schema") || !entry.has("function")
                    || !entry.has(REGISTRY_PROPERTY)
                    || !entry.get(REGISTRY_PROPERTY).isJsonObject()) {
                continue;
            }
            schemas.put(
                    FoundryRequestSchemaGenerator.key(
                            entry.get("schema").getAsString(),
                            entry.get("function").getAsString()),
                    entry.getAsJsonObject(REGISTRY_PROPERTY).deepCopy());
        }
        return schemas;
    }

    public static JsonObject findByServiceType(JsonArray registry, String serviceType) {
        if (serviceType == null || serviceType.isBlank()) {
            return null;
        }
        for (JsonElement element : registry) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject entry = element.getAsJsonObject();
            if (entry.has("serviceType")
                    && serviceType.equals(entry.get("serviceType").getAsString())
                    && entry.has(REGISTRY_PROPERTY)
                    && entry.get(REGISTRY_PROPERTY).isJsonObject()) {
                return entry.getAsJsonObject(REGISTRY_PROPERTY).deepCopy();
            }
        }
        return null;
    }
}
