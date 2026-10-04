package com.everyarrow.eventengine.plugins.console.domain;

/**
 * Safe, stable transport failure for DITTOE wizard discovery.
 *
 * <p>Messages must describe the failed contract boundary without including saved
 * connection values or connector class paths.</p>
 */
public final class DittoeDiscoveryException extends RuntimeException {
    private final String code;

    public DittoeDiscoveryException(String code, String message) {
        super(message);
        this.code = code;
    }

    public DittoeDiscoveryException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
