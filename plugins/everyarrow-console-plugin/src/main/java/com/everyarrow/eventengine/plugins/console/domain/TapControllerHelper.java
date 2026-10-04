package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.console.EveryArrowConsolePlugin;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles scheduler requests and dispatches them to the
 * controller queue.
 */
public final class TapControllerHelper {

    private static final Logger log = LoggerFactory.getLogger(TapControllerHelper.class);

    private TapControllerHelper() {
        /* utility class – prevent instantiation */
    }

    /**
     * Validates the request and enqueues it for asynchronous
     * processing by the controller micro‑service.
     *
     * @return a minimal JSON status document
     * @throws ServiceCallHandlerException if validation fails or the queue is
     *                                     unavailable
     */
    public static String handleScheduleRequest(ServiceCall serviceCall)
            throws ServiceCallHandlerException {

        try {
            SchedulerValidationUtils.validate(serviceCall);

            // Resolve principal ID via app-security.
            Engine engine = EveryArrowConsolePlugin.getEngine();
            ServiceCall principalCall = new ServiceCall();
            principalCall.setType(ConsoleServiceContracts.RESOLVE_PRINCIPAL);
            principalCall.setParams(serviceCall.getParams().deepCopy());
            ServiceCallResponse principalResponse = engine.execute(principalCall);
            JsonObject principalResult = principalResponse.getBodyAsObject() != null
                    ? principalResponse.getBodyAsObject()
                    : new JsonObject();
            String principalId = extractPrincipalId(principalResult);
            if (principalId.isBlank()) {
                principalId = authenticatedPrincipalId(serviceCall);
            }

            JsonObject payload = serviceCall.getParams().deepCopy();
            payload.remove("api_key");
            payload.remove("hash");
            payload.remove("auth_provider_id");
            payload.remove("email");
            String customerId = payloadCustomerId(payload);
            if (customerId.isBlank()) {
                customerId = authenticatedCustomerId(serviceCall);
            }
            if (!customerId.isBlank()) {
                payload.addProperty("customer_id", customerId);
            }
            payload.addProperty("principalId", principalId);

            JsonObject envelope = new JsonObject();
            envelope.addProperty("messageType", serviceCall.getType());
            envelope.add("payload", payload);

            dispatchToSwarm(engine, serviceCall.getType(), envelope);
            return "{\"status\":\"success\"}";

        } catch (Exception e) {
            throw new ServiceCallHandlerException("Failed to publish schedule request", e);
        }
    }

    private static void dispatchToSwarm(Engine engine, String messageType, JsonObject envelope) throws Exception {
        ServiceCall swarmCall = new ServiceCall(engine);
        swarmCall.setType("swarm.command.dispatch");
        swarmCall.setSource(ServiceCallSource.INTERNAL);
        swarmCall.setParams(envelope);
        swarmCall.putMetadata(InternalCallMetadata.PERCH_LIFECYCLE_CALL, true);
        swarmCall.putMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        log.info("[console] Dispatching {} directly to swarm.command.dispatch", messageType);
        ServiceCallResponse response = engine.execute(swarmCall);
        requireSuccessfulDispatch(response);
        log.info("[console] Swarm dispatch accepted {}", messageType);
    }

    static void requireSuccessfulDispatch(ServiceCallResponse response) {
        if (response == null) {
            throw new IllegalStateException("Swarm dispatch returned no response");
        }

        JsonObject body = response.getBodyAsObject();
        boolean failed = response.getHttpStatus() >= 400
                || body == null
                || body.has("error")
                || (body.has("status")
                    && "error".equalsIgnoreCase(body.get("status").getAsString()))
                || (body.has("success")
                    && body.get("success").isJsonPrimitive()
                    && !body.get("success").getAsBoolean());
        if (!failed) {
            return;
        }

        String message = "Swarm dispatch failed";
        if (body != null && body.has("message") && body.get("message").isJsonPrimitive()) {
            message = body.get("message").getAsString();
        } else if (body != null && body.has("error") && body.get("error").isJsonPrimitive()) {
            message = body.get("error").getAsString();
        }
        if (body != null && body.has("correlationId") && body.get("correlationId").isJsonPrimitive()) {
            message += " (correlationId=" + body.get("correlationId").getAsString() + ")";
        }
        throw new IllegalStateException(message);
    }

    private static String extractPrincipalId(JsonObject result) {
        if (result.has("principal_id")) return result.get("principal_id").getAsString();
        if (result.has("value")) return result.get("value").getAsString();
        if (result.has("id")) return result.get("id").getAsString();
        if (result.has("data") && result.get("data").isJsonObject()
                && result.getAsJsonObject("data").has("principal_id")) {
            return result.getAsJsonObject("data").get("principal_id").getAsString();
        }
        if (result.has("data") && result.get("data").isJsonPrimitive()) {
            return result.get("data").getAsString();
        }
        return "";
    }

    private static String authenticatedPrincipalId(ServiceCall serviceCall) {
        SecurityContext securityContext = serviceCall == null ? null : serviceCall.getSecurityContext();
        String principalId = securityContextValue(securityContext, "getPrincipalId");
        return principalId == null ? "" : principalId.trim();
    }

    private static String authenticatedCustomerId(ServiceCall serviceCall) {
        SecurityContext securityContext = serviceCall == null ? null : serviceCall.getSecurityContext();
        String customerId = securityContext == null ? null : securityContext.getCustomerId();
        return customerId == null ? "" : customerId.trim();
    }

    private static String payloadCustomerId(JsonObject payload) {
        if (payload == null || !payload.has("customer_id") || payload.get("customer_id").isJsonNull()) {
            return "";
        }
        return payload.get("customer_id").getAsString().trim();
    }

    private static String securityContextValue(Object securityContext, String getterName) {
        if (securityContext == null || getterName == null || getterName.isBlank()) {
            return null;
        }
        try {
            Object value = securityContext.getClass().getMethod(getterName).invoke(securityContext);
            return value instanceof String text && !text.isBlank() ? text : null;
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }
}
