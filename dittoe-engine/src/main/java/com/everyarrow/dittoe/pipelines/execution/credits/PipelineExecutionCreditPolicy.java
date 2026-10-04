package com.everyarrow.dittoe.pipelines.execution.credits;

import com.everyarrow.dittoe.pipelines.execution.PipelineExecutionStats;

/**
 * Written-row accounting. The configured rate is independent of pipeline outcome.
 */
public final class PipelineExecutionCreditPolicy {
    public static final long MINIMUM_PIPELINE_CREDITS = 1;
    public static final long PIPELINE_ROWS_PER_CREDIT = 1_000;
    public static final String SCHEMA_NAME = "finance";
    private final long rowsPerCredit;

    public PipelineExecutionCreditPolicy() {
        this(PIPELINE_ROWS_PER_CREDIT);
    }

    public PipelineExecutionCreditPolicy(long rowsPerCredit) {
        if (rowsPerCredit <= 0) {
            throw new IllegalArgumentException("rowsPerCredit must be positive");
        }
        this.rowsPerCredit = rowsPerCredit;
    }

    public long reservedCreditsFor(PipelineCreditRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        return MINIMUM_PIPELINE_CREDITS;
    }

    public long creditsFor(PipelineExecutionStats stats) {
        if (stats == null) {
            throw new IllegalArgumentException("stats is required");
        }
        return creditsForRows(stats.getRowsRead(), stats.getRowsWritten());
    }

    public long creditsForRows(long rowsRead, long rowsWritten) {
        if (rowsRead < 0 || rowsWritten < 0) {
            throw new IllegalArgumentException("row counts must be non-negative");
        }
        // Avoid overflowing when the written-row count is near Long.MAX_VALUE.
        return rowsWritten / rowsPerCredit + (rowsWritten % rowsPerCredit == 0 ? 0 : 1);
    }
}
