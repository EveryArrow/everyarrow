package com.everyarrow.installation;

/** Safe, stable diagnostic; never includes tokens, credentials or private state. */
public final class AuthorizationException extends RuntimeException {
    private final String reason;
    public AuthorizationException(String reason) { super(reason); this.reason = reason; }
    public String reason() { return reason; }
}
