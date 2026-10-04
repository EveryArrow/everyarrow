package com.everyarrow.eventengine.core.services.runtime;

/** Same-thread child propagation only. Never transfers delegation into executors or worker queues. */
public final class ImpersonationCallScope implements AutoCloseable {
    private static final ThreadLocal<ServiceCall> CURRENT = new ThreadLocal<>();
    private final ServiceCall previous;

    private ImpersonationCallScope(ServiceCall call) {
        previous = CURRENT.get();
        if (previous != null && previous.getSecurityContext() != null
                && previous.getSecurityContext().getImpersonationSessionId() != null) {
            SecurityContext inherited = previous.getSecurityContext().copy();
            inherited.setImpersonationParentCallId(previous.getId().toString());
            call.setSecurityContext(inherited);
            for (String key : new String[]{"http.authorization", "http.impersonation-session"}) {
                call.putMetadata(key, previous.getMetadata(key));
            }
            call.putMetadata("http.impersonation-request", call.getId().toString());
        }
        CURRENT.set(call);
    }

    public static ImpersonationCallScope enter(ServiceCall call) { return new ImpersonationCallScope(call); }

    @Override
    public void close() {
        if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
    }
}
