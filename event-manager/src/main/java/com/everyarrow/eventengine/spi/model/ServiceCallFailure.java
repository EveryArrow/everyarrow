package com.everyarrow.eventengine.spi.model;

import com.google.gson.JsonObject;

/** Structured internal failure details retained separately from the sanitized response body. */
public final class ServiceCallFailure {

    private final String code;
    private final String message;
    private final String exceptionType;
    private final boolean retryable;
    private final String correlationId;
    private final JsonObject evidence;
    private final transient Throwable cause;

    public ServiceCallFailure(
            String code,
            String message,
            String exceptionType,
            boolean retryable,
            String correlationId,
            JsonObject evidence,
            Throwable cause) {
        this.code = requireText(code, "code");
        this.message = message == null ? "" : message;
        this.exceptionType = exceptionType == null ? "unknown" : exceptionType;
        this.retryable = retryable;
        this.correlationId = requireText(correlationId, "correlationId");
        this.evidence = evidence == null ? new JsonObject() : evidence.deepCopy();
        this.cause = cause;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public String getExceptionType() {
        return exceptionType;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public JsonObject getEvidence() {
        return evidence.deepCopy();
    }

    public Throwable getCause() {
        return cause;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value;
    }
}
