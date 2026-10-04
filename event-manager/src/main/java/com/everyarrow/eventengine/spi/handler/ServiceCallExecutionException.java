package com.everyarrow.eventengine.spi.handler;

import com.everyarrow.eventengine.spi.model.ServiceCallFailure;

/** Raised by an adapter when a completed ServiceCall response represents failure. */
public final class ServiceCallExecutionException extends ServiceCallHandlerException {

    private static final long serialVersionUID = 1L;

    private final ServiceCallFailure failure;

    public ServiceCallExecutionException(ServiceCallFailure failure) {
        super(message(failure), failure == null ? null : failure.getCause());
        if (failure == null) {
            throw new IllegalArgumentException("failure is required");
        }
        this.failure = failure;
    }

    public ServiceCallFailure getFailure() {
        return failure;
    }

    public boolean isRetryable() {
        return failure.isRetryable();
    }

    private static String message(ServiceCallFailure failure) {
        if (failure == null) {
            return "ServiceCall failed";
        }
        return "ServiceCall failed: " + failure.getCode() + " (correlationId="
                + failure.getCorrelationId() + ")";
    }
}
