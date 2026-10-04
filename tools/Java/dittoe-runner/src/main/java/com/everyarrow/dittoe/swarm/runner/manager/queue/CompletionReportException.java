package com.everyarrow.dittoe.swarm.runner.manager.queue;

/** Indicates that a terminal result is durable locally but not yet broker-confirmed. */
public final class CompletionReportException extends RuntimeException {
    public CompletionReportException(String message, Throwable cause) {
        super(message, cause);
    }
}
