package com.everyarrow.eventengine.boot;

import com.everyarrow.eventengine.core.credits.ExecutionCreditDeniedException;
import com.everyarrow.eventengine.core.hooks.HookManager;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.hooks.SecurityAuthenticationException;
import com.everyarrow.eventengine.core.services.plugins.PluginManager;
import com.everyarrow.eventengine.core.services.registry.ServiceRegistry;
import com.everyarrow.eventengine.core.services.runtime.GenericProcessHandler;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.handler.PluginExecutionException;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.everyarrow.eventengine.spi.model.ServiceCallFailure;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;

final class ServiceCallPipeline {

    private static final Logger logger = Logger.getLogger(ServiceCallPipeline.class.getName());

    private final Engine engine;
    private final ServiceRegistry registry;
    private final HookManager hookManager;
    private final PluginManager pluginManager;
    private final HandlerMethodInvoker handlerInvoker;
    private final Function<String, ServiceCallHandler> handlerResolver;

    ServiceCallPipeline(Engine engine,
                        ServiceRegistry registry,
                        HookManager hookManager,
                        PluginManager pluginManager) {
        this(engine, registry, hookManager, pluginManager, null);
    }

    ServiceCallPipeline(Engine engine,
                        ServiceRegistry registry,
                        HookManager hookManager,
                        PluginManager pluginManager,
                        Function<String, ServiceCallHandler> handlerResolver) {
        this.engine = engine;
        this.registry = registry;
        this.hookManager = hookManager;
        this.pluginManager = pluginManager;
        this.handlerInvoker = new HandlerMethodInvoker(registry);
        this.handlerResolver = handlerResolver == null ? this::handlerFor : handlerResolver;
    }

    ServiceCallResponse execute(ServiceCall call) throws Exception {
        requireServiceCall(call);
        call.setEngine(engine);

        long startedAt = System.currentTimeMillis();
        String serviceType = serviceType(call);
        try {
            hookManager.beforeHandlerResolution(call);

            ServiceCallHandler handler = handlerResolver.apply(serviceType);
            if (handler == null) {
                throw new ServiceNotFoundException(serviceType);
            }
            call.setHandler(handler);
            var definition = registry.getDefinition(serviceType);
            var purpose = definition == null || definition.getAnnotations() == null
                    || definition.getAnnotations().call == null
                    ? com.everyarrow.eventengine.spi.model.UsagePurpose.OPERATION
                    : definition.getAnnotations().call.usagePurpose;
            call.getExecutionContext().bindUsagePurpose(purpose);
            hookManager.before(call);

            JsonElement resultBody = handlerInvoker.invoke(handler, serviceType, call);
            call.getExecutionContext().throwIfFailureRecorded();
            throwIfFailureResult(resultBody);
            hookManager.after(call, resultBody);
            long durationMs = durationSince(startedAt);
            call.putMetadata("execution.status", "SUCCEEDED");
            call.putMetadata("execution.duration_ms", durationMs);
            return ServiceCallResponse.success(serviceType, resultBody, durationMs)
                    .withHttpStatus(resultHttpStatus(resultBody));
        } catch (Exception ex) {
            ServiceCallFailure failure = failureFrom(call, ex);
            recordFailureMetadata(call, failure);
            hookManager.error(call, ex);
            return ServiceCallResponse.failure(
                    serviceType,
                    failureResponseBody(ex, failure.getCorrelationId()),
                    durationSince(startedAt),
                    resolveHttpStatus(ex),
                    failure);
        }
    }

    private int resultHttpStatus(JsonElement resultBody) {
        if (resultBody == null || !resultBody.isJsonObject()) {
            return 200;
        }
        JsonObject body = resultBody.getAsJsonObject();
        if (body.has("success") && body.get("success").isJsonPrimitive()
                && body.get("success").getAsJsonPrimitive().isBoolean()
                && !body.get("success").getAsBoolean()) {
            return 500;
        }
        if (body.has("status") && body.get("status").isJsonPrimitive()
                && "error".equalsIgnoreCase(body.get("status").getAsString())) {
            return 500;
        }
        return 200;
    }

    private void throwIfFailureResult(JsonElement resultBody) {
        if (resultHttpStatus(resultBody) >= 400) {
            throw new HandlerResultFailureException(resultBody);
        }
    }

    private JsonElement failureResponseBody(Exception ex, String correlationId) {
        if (ex instanceof HandlerResultFailureException resultFailure) {
            JsonElement resultBody = resultFailure.resultBody.deepCopy();
            if (resultBody.isJsonObject()) {
                resultBody.getAsJsonObject().addProperty("correlationId", correlationId);
            }
            return resultBody;
        }
        return sanitizedErrorBody(ex, correlationId);
    }

    private ServiceCallHandler handlerFor(String serviceType) {
        ServiceCallHandler handler = registry.get(serviceType);
        if (handler instanceof GenericProcessHandler && hasIndexedConcreteHandler(serviceType)) {
            registerLazyHandler(serviceType);
            ServiceCallHandler preferred = registry.get(serviceType);
            if (preferred != null) {
                return preferred;
            }
        }
        if (handler != null) {
            return handler;
        }

        registerLazyHandler(serviceType);
        return registry.get(serviceType);
    }

    private boolean hasIndexedConcreteHandler(String serviceType) {
        return pluginManager.getHandlerClassNameForService(serviceType)
                .filter(className -> !isGenericProcessHandlerName(className))
                .isPresent();
    }

    private boolean isGenericProcessHandlerName(String className) {
        return GenericProcessHandler.class.getName().equals(className)
                || GenericProcessHandler.class.getSimpleName().equals(className);
    }

    private void registerLazyHandler(String serviceType) {
        try {
            var definition = pluginManager.getDefinition(serviceType);
            var handlerClassName = pluginManager.getHandlerClassNameForService(serviceType);

            if (definition.isEmpty() || handlerClassName.isEmpty()) {
                return;
            }

            Class<?> handlerClass = resolveHandlerClass(handlerClassName.get());
            if (!ServiceCallHandler.class.isAssignableFrom(handlerClass)) {
                return;
            }

            ServiceCallHandler handler = instantiateHandler(handlerClass.asSubclass(ServiceCallHandler.class));
            registry.register(serviceType, handler, definition.get());
        } catch (Throwable ex) {
            String summary = safeMessage(ex);
            logger.warning(() -> "Failed to lazily register handler for " + serviceType + ": " + summary);
            throw new LazyHandlerRegistrationException(serviceType, rootCause(ex));
        }
    }

    private Class<?> resolveHandlerClass(String className) {
        return pluginManager.findClass(className)
                .orElseGet(() -> loadHostClass(className));
    }

    private Class<?> loadHostClass(String className) {
        try {
            return getClass().getClassLoader().loadClass(className);
        } catch (ClassNotFoundException ex) {
            throw new RuntimeException(ex);
        }
    }

    private ServiceCallHandler instantiateHandler(Class<? extends ServiceCallHandler> handlerClass) throws Exception {
        for (Constructor<?> constructor : handlerClass.getConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length == 1 && parameters[0].equals(Engine.class)) {
                return (ServiceCallHandler) constructor.newInstance(engine);
            }
        }

        Constructor<? extends ServiceCallHandler> noArg = handlerClass.getDeclaredConstructor();
        noArg.setAccessible(true);
        return noArg.newInstance();
    }

    private JsonObject sanitizedErrorBody(Exception ex, String correlationId) {
        logger.warning(() -> "ServiceCall failed correlationId=" + correlationId
                + " type=" + (ex == null ? "unknown" : ex.getClass().getSimpleName())
                + " message=" + redact(ex == null ? null : ex.getMessage()));

        JsonObject body = new JsonObject();
        body.addProperty("error", clientErrorMessage(ex));
        if (ex instanceof ExecutionCreditDeniedException creditDenied) {
            body.addProperty("reason", creditDenied.getReason().name());
            body.addProperty("creditsRequired", creditDenied.getCreditsRequired());
            body.addProperty("creditsAvailable", creditDenied.getCreditsAvailable());
        }
        body.addProperty("correlationId", correlationId);
        return body;
    }

    private ServiceCallFailure failureFrom(ServiceCall call, Exception ex) {
        String correlationId = UUID.randomUUID().toString();
        JsonObject evidence = call.getExecutionContext().evidenceSnapshot();

        if (ex instanceof PluginExecutionException pluginFailure) {
            pluginFailure.getEvidence().entrySet().forEach(entry ->
                    evidence.add(entry.getKey(), entry.getValue().deepCopy()));
        }

        return new ServiceCallFailure(
                failureCode(ex),
                safeFailureMessage(ex),
                ex == null ? "unknown" : ex.getClass().getName(),
                isRetryable(ex),
                correlationId,
                evidence,
                ex);
    }

    private String failureCode(Exception ex) {
        if (ex instanceof PluginExecutionException pluginFailure) {
            return pluginFailure.getFailureCode();
        }
        if (ex instanceof SecurityAuthenticationException) {
            return "security.authentication_failed";
        }
        if (ex instanceof SecurityAccessDeniedException) {
            return "security.access_denied";
        }
        if (ex instanceof ExecutionCreditDeniedException) {
            return "credits.execution_denied";
        }
        if (ex instanceof ServiceNotFoundException) {
            return "service.not_found";
        }
        if (ex instanceof HandlerResultFailureException) {
            return "service.returned_failure";
        }
        if (isInvalidDatabaseParameter(ex)) return "request.invalid_parameter";
        return "service.unhandled_failure";
    }

    private boolean isRetryable(Exception ex) {
        if (ex instanceof PluginExecutionException pluginFailure) {
            return pluginFailure.isRetryable();
        }
        return !(ex instanceof SecurityAuthenticationException
                || ex instanceof SecurityAccessDeniedException
                || ex instanceof ExecutionCreditDeniedException
                || ex instanceof ServiceNotFoundException
                || ex instanceof HandlerResultFailureException
                || ex instanceof IllegalArgumentException
                || isInvalidDatabaseParameter(ex));
    }

    private void recordFailureMetadata(ServiceCall call, ServiceCallFailure failure) {
        call.putMetadata("execution.status", "FAILED");
        call.putMetadata("execution.correlation_id", failure.getCorrelationId());
        call.putMetadata("execution.failure_code", failure.getCode());
        call.putMetadata("execution.retryable", failure.isRetryable());
        call.putMetadata("execution.failure_evidence", failure.getEvidence());
    }

    private String clientErrorMessage(Exception ex) {
        if (ex instanceof SecurityAuthenticationException) {
            return "Authentication failed";
        }
        if (ex instanceof SecurityAccessDeniedException) {
            return "Access denied";
        }
        if (ex instanceof ExecutionCreditDeniedException) {
            return "Execution credit denied";
        }
        if (ex instanceof ServiceNotFoundException) {
            return "Service not found";
        }
        if (isInvalidDatabaseParameter(ex)) return "Invalid request parameters";
        return "Internal server error";
    }

    private int resolveHttpStatus(Exception ex) {
        if (ex instanceof SecurityAuthenticationException) {
            return 401;
        }
        if (ex instanceof SecurityAccessDeniedException) {
            return 403;
        }
        if (ex instanceof ExecutionCreditDeniedException) {
            return 402;
        }
        if (ex instanceof ServiceNotFoundException) {
            return 404;
        }
        if (isInvalidDatabaseParameter(ex)) return 400;
        return 500;
    }

    private boolean isInvalidDatabaseParameter(Exception ex) {
        return rootCause(ex) instanceof java.sql.SQLException sql
                && "22023".equals(sql.getSQLState());
    }

    private static String redact(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        return message
                .replaceAll("(?i)(api[_-]?key|secret|token|password)=\\S+", "$1=[REDACTED]")
                .replaceAll("(?i)(Bearer|ApiKey|Api-Key)\\s+\\S+", "$1 [REDACTED]");
    }

    static String safeMessage(Throwable ex) {
        Throwable root = rootCause(ex);
        if (root == null) {
            return "Unknown handler registration failure";
        }
        String message = redact(root.getMessage());
        return root.getClass().getSimpleName() + (message.isBlank() ? "" : ": " + message);
    }

    private static String safeFailureMessage(Throwable ex) {
        Throwable root = rootCause(ex);
        return root == null ? "" : redact(root.getMessage());
    }

    private static Throwable rootCause(Throwable ex) {
        Throwable current = ex;
        while (current != null && current.getCause() != null && current.getCause() != current) {
            if (current instanceof InvocationTargetException || current.getMessage() == null || current.getMessage().isBlank()) {
                current = current.getCause();
                continue;
            }
            current = current.getCause();
        }
        return current;
    }

    private long durationSince(long startedAt) {
        return System.currentTimeMillis() - startedAt;
    }

    private String serviceType(ServiceCall call) {
        String serviceType = call.getType();
        if (serviceType == null || serviceType.isEmpty()) {
            return "unknown";
        }
        return serviceType;
    }

    private void requireServiceCall(ServiceCall call) {
        if (call == null) {
            throw new IllegalArgumentException("ServiceCall must not be null");
        }
    }

    private static final class LazyHandlerRegistrationException extends RuntimeException {
        private LazyHandlerRegistrationException(String serviceType, Throwable cause) {
            super("Failed to initialize handler for " + serviceType + ": " + safeMessage(cause), cause);
        }
    }

    private static final class ServiceNotFoundException extends RuntimeException {
        private ServiceNotFoundException(String serviceType) {
            super("Service not found: " + serviceType);
        }
    }

    private static final class HandlerResultFailureException extends RuntimeException {
        private final JsonElement resultBody;

        private HandlerResultFailureException(JsonElement resultBody) {
            super(failureResultMessage(resultBody));
            this.resultBody = resultBody.deepCopy();
        }

        private static String failureResultMessage(JsonElement resultBody) {
            if (resultBody != null && resultBody.isJsonObject()) {
                JsonObject body = resultBody.getAsJsonObject();
                if (body.has("message") && body.get("message").isJsonPrimitive()) {
                    return body.get("message").getAsString();
                }
                if (body.has("error") && body.get("error").isJsonPrimitive()) {
                    return body.get("error").getAsString();
                }
            }
            return "Handler returned a failure result";
        }
    }
}
