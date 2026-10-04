package com.everyarrow.eventengine.spi.handler;

import com.google.gson.JsonObject;

/**
 * Structured failure raised by a plugin when Event Manager must treat the
 * ServiceCall as failed while retaining safe diagnostic evidence.
 */
public final class PluginExecutionException extends ServiceCallHandlerException {

    private static final long serialVersionUID = 1L;

    private final String failureCode;
    private final boolean retryable;
    private final JsonObject evidence;

    public PluginExecutionException(
            String failureCode,
            String message,
            boolean retryable,
            JsonObject evidence,
            Throwable cause) {
        super(message, cause);
        if (failureCode == null || failureCode.isBlank()) {
            throw new IllegalArgumentException("failureCode is required");
        }
        this.failureCode = failureCode;
        this.retryable = retryable;
        this.evidence = evidence == null ? new JsonObject() : evidence.deepCopy();
    }

    public String getFailureCode() {
        return failureCode;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public JsonObject getEvidence() {
        return evidence.deepCopy();
    }
}
