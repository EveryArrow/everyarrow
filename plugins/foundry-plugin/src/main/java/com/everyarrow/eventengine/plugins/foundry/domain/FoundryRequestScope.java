package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Carries security-hook principal values across Foundry's legacy dispatch wrapper.
 */
public final class FoundryRequestScope {
    private static final String SECURITY_KEY = "_security";
    private static final String[] PRINCIPAL_KEYS = {
            "auth_provider_id",
            "email",
            "api_key",
            "principal_id",
            "client_id",
            "customer_id",
            "customer_principal_id",
            "console_id"
    };

    private final Map<String, String> values;

    private FoundryRequestScope(Map<String, String> values) {
        this.values = values;
    }

    public static FoundryRequestScope from(JsonObject params) {
        Map<String, String> scopedValues = new LinkedHashMap<>();
        JsonObject security = params != null
                && params.has(SECURITY_KEY)
                && params.get(SECURITY_KEY).isJsonObject()
                ? params.getAsJsonObject(SECURITY_KEY)
                : null;

        for (String key : PRINCIPAL_KEYS) {
            String value = text(security, key);
            if (value == null) {
                value = text(params, key);
            }
            if (value != null) {
                scopedValues.put(key, value);
            }
        }

        return new FoundryRequestScope(scopedValues);
    }

    public JsonObject applyTo(JsonObject params) {
        JsonObject scopedParams = params == null ? new JsonObject() : params;
        String authenticatedCustomerId = values.get("customer_id");
        String suppliedCustomerId = text(scopedParams, "customer_id");
        if (authenticatedCustomerId != null
                && suppliedCustomerId != null
                && !authenticatedCustomerId.equals(suppliedCustomerId)) {
            throw new SecurityAccessDeniedException("Request customer_id does not match authenticated customer scope");
        }

        for (Map.Entry<String, String> entry : values.entrySet()) {
            scopedParams.addProperty(entry.getKey(), entry.getValue());
        }

        if (!values.isEmpty()) {
            JsonObject security = scopedParams.has(SECURITY_KEY) && scopedParams.get(SECURITY_KEY).isJsonObject()
                    ? scopedParams.getAsJsonObject(SECURITY_KEY)
                    : new JsonObject();
            for (Map.Entry<String, String> entry : values.entrySet()) {
                security.addProperty(entry.getKey(), entry.getValue());
            }
            scopedParams.add(SECURITY_KEY, security);
        }

        return scopedParams;
    }

    public String customerId() {
        return values.get("customer_id");
    }

    private static String text(JsonObject object, String key) {
        if (object == null || key == null || !object.has(key)) {
            return null;
        }
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return null;
        }
        String value = element.getAsString();
        return value == null || value.isBlank() ? null : value.trim();
    }
}
