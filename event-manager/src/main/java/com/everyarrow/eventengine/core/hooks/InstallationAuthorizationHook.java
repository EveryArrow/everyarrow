package com.everyarrow.eventengine.core.hooks;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.core.services.installation.InstallationAuthorizationHandler;
import com.everyarrow.eventengine.core.services.credits.ExecutionCreditStatusHandler;
import com.everyarrow.eventengine.core.services.metadata.HealthCheckHandler;
import com.everyarrow.installation.AuthorizationException;
import com.everyarrow.installation.InstallationAuthorization;
import java.util.Objects;
import java.util.function.Consumer;

/** Installation admission follows principal security and precedes usage reservation. */
public final class InstallationAuthorizationHook implements ServiceHook {
    private static final java.util.Set<Class<?>> CONTROL_HANDLERS = java.util.Set.of(
            InstallationAuthorizationHandler.class, ExecutionCreditStatusHandler.class, HealthCheckHandler.class);
    private final Consumer<String> authorize;
    public InstallationAuthorizationHook() { this(scope -> InstallationAuthorization.fromEnvironment(key -> com.everyarrow.utilities.environment.Environment.getInstance().get(key, null)).require(scope)); }
    public InstallationAuthorizationHook(Consumer<String> authorize) { this.authorize = Objects.requireNonNull(authorize); }
    @Override public void before(ServiceCall call) {
        if (call == null) throw new SecurityAccessDeniedException("INSTALLATION_CALL_REQUIRED");
        if (isControlCall(call)) return;
        // Reuse Security's existing trusted internal resolver path, not a caller parameter.
        if (call.getSource() == ServiceCallSource.INTERNAL && call.getSecurityContext() != null
                && call.getSecurityContext().isSystemCall()
                && Boolean.TRUE.equals(call.getMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA))) return;
        if (call.getSource() == ServiceCallSource.INTERNAL && call.getSecurityContext() != null
                && call.getSecurityContext().isAuthenticated()
                && (Boolean.TRUE.equals(call.getMetadata(com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata.INSTALLATION_HEALTH_PROBE))
                    || Boolean.TRUE.equals(call.getMetadata(com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata.INSTALLATION_COMPLETION_CALL)))) return;
        try {
            authorize.accept("event_manager");
            call.putMetadata(com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata.INSTALLATION_ADMITTED, true);
        }
        catch (AuthorizationException ex) { throw new SecurityAccessDeniedException(ex.reason()); }
    }
    @Override public void after(ServiceCall call, Object result) {
        // Admission only; completion and accounting remain owned by existing hooks.
    }

    public static boolean isControlCall(ServiceCall call) {
        if (call == null || call.getHandler() == null) return false;
        Class<?> handler = call.getHandler().getClass();
        // Resolved, built-in handlers own these surfaces. Names supplied by requests do not grant exemption.
        return CONTROL_HANDLERS.contains(handler);
    }

    /** Diagnostic tracking only, before lazy handler resolution. Never use this to grant admission. */
    public static boolean isControlDefinition(com.everyarrow.eventengine.spi.model.ServiceCallDefinition definition) {
        if (definition == null) return false;
        String handlerName = definition.getHandlerClass();
        if (handlerName == null || handlerName.isBlank()) handlerName = definition.getClassName();
        for (Class<?> handler : CONTROL_HANDLERS) {
            if (handler.getName().equals(handlerName)) return true;
        }
        return false;
    }
}
