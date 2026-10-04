package com.everyarrow.eventengine.plugins.console.processors;

import java.util.Objects;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.console.model.PerchHelper;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.google.gson.JsonObject;

public abstract class BaseProcessor implements ServiceCallHandler {

    protected final Engine engine;

    protected BaseProcessor(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine is required");
    }

    protected ServiceCall newServiceCall(JsonObject params, String type, String source) {
        ServiceCall call = new ServiceCall(engine);
        call.setParams(params == null ? new JsonObject() : params);
        call.setType(type);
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

    protected ServiceCall safeParentCall(ServiceCall call, String fallbackType) {
        if (call == null) {
            return newServiceCall(new JsonObject(), fallbackType, (String) null);
        }
        call.setEngine(engine);
        if (call.getParams() == null) {
            call.setParams(new JsonObject());
        }
        return call;
    }

    protected PerchHelper perchHelper() {
        return new PerchHelper();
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
}
