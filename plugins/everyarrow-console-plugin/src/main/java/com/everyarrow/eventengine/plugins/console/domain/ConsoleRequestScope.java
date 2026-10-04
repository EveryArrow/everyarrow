package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Carries authenticated principal scope across the legacy console dispatch envelope.
 */
public final class ConsoleRequestScope {
    private static final String SECURITY_KEY = "_security";
    private static final Set<String> TENANT_SCOPE_KEYS = Set.of(
            "client_id",
            "customer_id",
            "customer_principal_id",
            "console_id");

    private final Map<String, String> values;

    private ConsoleRequestScope(Map<String, String> values) {
        this.values = values;
    }

    /**
     * Builds request scope exclusively from engine-authenticated state. Request
     * parameters are intentionally ignored so they cannot become tenant scope.
     */
    public static ConsoleRequestScope from(SecurityContext context) {
        Map<String, String> scopedValues = new LinkedHashMap<>();
        if (context == null || !context.isAuthenticated()) {
            return new ConsoleRequestScope(scopedValues);
        }

        put(scopedValues, "auth_provider_id", context.getAuthProviderId());
        put(scopedValues, "email", context.getEmail());
        put(scopedValues, "principal_id", context.getPrincipalId());
        put(scopedValues, "client_id", context.getClientId());
        put(scopedValues, "customer_id", context.getCustomerId());
        put(scopedValues, "customer_principal_id", context.getCustomerPrincipalId());
        put(scopedValues, "console_id", context.getConsoleId());
        return new ConsoleRequestScope(scopedValues);
    }

    public JsonObject applyTo(JsonObject params) {
        return applyTo(params, values.keySet());
    }

    /**
     * Applies tenant scope to a request whose principal and identity fields
     * describe an administrative target. The authenticated actor remains
     * available under {@code _security} without becoming that target.
     */
    public JsonObject applyToAdministrativeTarget(JsonObject params) {
        return applyTo(params, TENANT_SCOPE_KEYS);
    }

    private JsonObject applyTo(JsonObject params, Set<String> topLevelScopeKeys) {
        JsonObject scopedParams = params == null ? new JsonObject() : params;
        String authenticatedCustomerId = values.get("customer_id");
        String suppliedCustomerId = text(scopedParams, "customer_id");
        if (authenticatedCustomerId != null
                && suppliedCustomerId != null
                && !authenticatedCustomerId.equals(suppliedCustomerId)) {
            throw new SecurityAccessDeniedException("Request customer_id does not match authenticated customer scope");
        }

        if (authenticatedCustomerId == null) {
            scopedParams.remove("customer_id");
        }

        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (!topLevelScopeKeys.contains(entry.getKey())) {
                continue;
            }
            // Explicit operation parameters can identify an administrative target.
            // Keep the authenticated actor in _security without replacing that target.
            if (text(scopedParams, entry.getKey()) == null) {
                scopedParams.addProperty(entry.getKey(), entry.getValue());
            }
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

    private static void put(Map<String, String> values, String key, String value) {
        if (value != null && !value.isBlank()) {
            values.put(key, value.trim());
        }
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
