package com.everyarrow.eventengine.plugins.foundry.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

public abstract class BaseProcessor implements ServiceCallHandler {
    private static final String RESOLVE_PRINCIPAL = "security.access_control.resolve_principal";
    private static final ConcurrentHashMap<String, String> CUSTOMER_ID_CACHE = new ConcurrentHashMap<>();
    protected final Engine engine;

    @FunctionalInterface
    protected interface ProcessorWork<T> {
        T execute(ServiceCall call) throws Exception;
    }

    protected BaseProcessor(Engine engine) {
        this.engine = engine;
    }

    protected ServiceCall newServiceCall(JsonObject params, String type) {
        ServiceCall call = new ServiceCall();
        call.setParams(params == null ? new JsonObject() : params);
        call.setType(type);
        call.setSource(ServiceCallSource.INTERNAL);
        call.setEngine(engine);
        return call;
    }

    protected ServiceCall newServiceCall(JsonObject params, String type, String source) {
        ServiceCall call = newServiceCall(params, type);
        call.setSource(sourceFrom(source));
        return call;
    }

    protected ServiceCall newServiceCall(ServiceCall parent, JsonObject params, String type) {
        ServiceCall call = newServiceCall(
                params,
                type,
                parent == null || parent.getSource() == null ? null : parent.getSource().name());
        if (parent == null) {
            return call;
        }

        call.getMetadata().putAll(parent.getMetadata());
        call.setSecurityContext(copySecurityContext(parent.getSecurityContext()));
        call.putMetadata("parent.serviceCallId", parent.getId().toString());
        return call;
    }

    protected <T> T trackProcessor(ServiceCall call, ProcessorWork<T> work) throws Exception {
        return work.execute(safeCall(call));
    }

    protected String requireStringParam(ServiceCall serviceCall, String key) {
        JsonElement value = serviceCall.getParams().get(key);
        if (value == null || value.isJsonNull()) {
            throw new IllegalArgumentException("Missing required parameter: " + key);
        }
        return value.getAsString();
    }

    protected String optionalStringParam(ServiceCall serviceCall, String key) {
        JsonElement value = serviceCall.getParams().get(key);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        String text = value.getAsString();
        return text == null || text.isBlank() ? null : text;
    }

    protected JsonObject applyResolvedSecurityScope(JsonObject params) {
        JsonObject scopedParams = params == null ? new JsonObject() : params;
        if (hasNonBlank(scopedParams, "customer_id")) {
            return scopedParams;
        }

        String authProviderId = firstString(scopedParams, "auth_provider_id");
        String email = firstString(scopedParams, "email");
        String customerId = resolveCustomerId(authProviderId, email);
        if (customerId == null) {
            return scopedParams;
        }

        scopedParams.addProperty("customer_id", customerId);
        JsonObject security = scopedParams.has("_security") && scopedParams.get("_security").isJsonObject()
                ? scopedParams.getAsJsonObject("_security")
                : new JsonObject();
        security.addProperty("customer_id", customerId);
        scopedParams.add("_security", security);
        return scopedParams;
    }

    protected static String firstString(JsonObject object, String... keys) {
        if (object == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (!hasNonBlank(object, key)) {
                continue;
            }
            return object.get(key).getAsString().trim();
        }
        if (object.has("data") && object.get("data").isJsonObject()) {
            return firstString(object.getAsJsonObject("data"), keys);
        }
        return null;
    }

    protected static boolean hasNonBlank(JsonObject object, String key) {
        if (object == null || key == null || !object.has(key)) {
            return false;
        }
        JsonElement value = object.get(key);
        return value != null && !value.isJsonNull() && value.isJsonPrimitive() && !value.getAsString().isBlank();
    }

    private ServiceCall safeCall(ServiceCall call) {
        if (call == null) {
            return newServiceCall(new JsonObject(), getClass().getSimpleName());
        }
        call.setEngine(engine);
        if (call.getParams() == null) {
            call.setParams(new JsonObject());
        }
        return call;
    }

    protected ServiceCall safeParentCall(ServiceCall call, String fallbackType) {
        if (call == null) {
            return newServiceCall(new JsonObject(), fallbackType);
        }
        call.setEngine(engine);
        if (call.getParams() == null) {
            call.setParams(new JsonObject());
        }
        return call;
    }

    private ServiceCallSource sourceFrom(String source) {
        if (source == null || source.isBlank()) {
            return ServiceCallSource.INTERNAL;
        }
        try {
            return ServiceCallSource.valueOf(source.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return ServiceCallSource.INTERNAL;
        }
    }

    private SecurityContext copySecurityContext(SecurityContext original) {
        if (original == null) {
            return null;
        }
        SecurityContext copy = new SecurityContext();
        copy.setCredentialType(original.getCredentialType());
        copy.setServiceType(original.getServiceType());
        copy.setDefinitionSource(original.getDefinitionSource());
        copy.setTargetApplication(original.getTargetApplication());
        copy.setTargetConsoleId(original.getTargetConsoleId());
        copy.setTargetSystem(original.getTargetSystem());
        copy.setCallSource(original.getCallSource());
        copy.setAuthProviderId(original.getAuthProviderId());
        copy.setEmail(original.getEmail());
        copy.setPrincipalId(original.getPrincipalId());
        copy.setClientId(original.getClientId());
        copy.setCustomerId(original.getCustomerId());
        copy.setCustomerPrincipalId(original.getCustomerPrincipalId());
        copy.setConsoleId(original.getConsoleId());
        copy.setAuthenticated(original.isAuthenticated());
        copy.setSystemCall(original.isSystemCall());
        copy.setPublicRoute(original.isPublicRoute());
        original.getRoles().forEach(copy::addRole);
        original.getPermissions().forEach(copy::addPermission);
        return copy;
    }

    private String resolveCustomerId(String authProviderId, String email) {
        if ((authProviderId == null || authProviderId.isBlank())
                && (email == null || email.isBlank())) {
            return null;
        }

        String cacheKey = authProviderId != null && !authProviderId.isBlank()
                ? "auth:" + authProviderId
                : "email:" + email.toLowerCase(Locale.ROOT);

        return CUSTOMER_ID_CACHE.computeIfAbsent(cacheKey, ignored -> {
            try {
                JsonObject resolveParams = new JsonObject();
                if (authProviderId != null && !authProviderId.isBlank()) {
                    resolveParams.addProperty("auth_provider_id", authProviderId);
                }
                if (email != null && !email.isBlank()) {
                    resolveParams.addProperty("email", email);
                }
                ServiceCall resolveCall = new ServiceCall();
                resolveCall.setType(RESOLVE_PRINCIPAL);
                resolveCall.setParams(resolveParams);
                resolveCall.setEngine(engine);
                ServiceCallResponse response = engine.execute(resolveCall);
                JsonObject body = response.getBodyAsObject() != null ? response.getBodyAsObject() : new JsonObject();
                return firstString(body, "customer_id", "value", "id");
            } catch (Exception ignoredException) {
                return null;
            }
        });
    }
}
