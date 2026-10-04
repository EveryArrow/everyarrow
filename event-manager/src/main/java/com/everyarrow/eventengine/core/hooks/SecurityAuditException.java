package com.everyarrow.eventengine.core.hooks;

/** Dispatch/result must fail when a mandatory security audit cannot be persisted. */
public final class SecurityAuditException extends RuntimeException {
    public SecurityAuditException() { super("Security audit unavailable; operation outcome may be unknown"); }
}
