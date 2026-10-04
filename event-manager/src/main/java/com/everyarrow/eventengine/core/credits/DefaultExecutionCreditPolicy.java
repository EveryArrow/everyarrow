package com.everyarrow.eventengine.core.credits;

/**
 * Configurable operation and successfully written target-row rates.
 * Transport types are reporting context, not pricing tiers.
 */
public final class DefaultExecutionCreditPolicy implements ExecutionCreditPolicy {
    public static final long REST_SERVICE_CALL_CREDITS = 1;
    public static final long WEBHOOK_SERVICE_CALL_CREDITS = 1;
    public static final long INTERNAL_SERVICE_CALL_CREDITS = 1;
    /** Historical API constants; the policy no longer uses transport price tiers. */
    @Deprecated public static final long QUEUE_MESSAGE_CREDITS = 3;
    @Deprecated public static final long SCHEDULED_JOB_CREDITS = 3;
    @Deprecated public static final long WEBSOCKET_COMMAND_CREDITS = 10;
    public static final long MINIMUM_PIPELINE_CREDITS = 1;
    public static final long PIPELINE_ROWS_PER_CREDIT = 1_000;
    private final long rowsPerCredit;
    private final long operationCredits;

    public DefaultExecutionCreditPolicy() {
        this(PIPELINE_ROWS_PER_CREDIT, REST_SERVICE_CALL_CREDITS);
    }

    public DefaultExecutionCreditPolicy(long rowsPerCredit, long operationCredits) {
        if (rowsPerCredit <= 0 || operationCredits <= 0) {
            throw new IllegalArgumentException("Credit rates must be positive");
        }
        this.rowsPerCredit = rowsPerCredit;
        this.operationCredits = operationCredits;
    }

    @Override
    public long reservedCreditsFor(ExecutionCreditRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        if (!request.billable()) {
            return 0;
        }
        return request.executionType() == ExecutionType.PIPELINE_RUN
                ? MINIMUM_PIPELINE_CREDITS : operationCredits;
    }

    @Override
    public long pipelineCredits(long rowsRead, long rowsWritten) {
        if (rowsRead < 0 || rowsWritten < 0) {
            throw new IllegalArgumentException("row counts must be non-negative");
        }
        return rowsWritten / rowsPerCredit + (rowsWritten % rowsPerCredit == 0 ? 0 : 1);
    }
}
