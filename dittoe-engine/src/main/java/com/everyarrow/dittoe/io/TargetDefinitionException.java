package com.everyarrow.dittoe.io;

/**
 * Connector-authored validation context. Keep the message user-safe and preserve any original cause.
 * The cause is diagnostic data; callers must not treat a full stack trace as a sanitized user message.
 */
public final class TargetDefinitionException extends IllegalArgumentException {
    public TargetDefinitionException(String message) {
        super(message);
    }

    public TargetDefinitionException(String message, Throwable cause) {
        super(message, cause);
    }
}
