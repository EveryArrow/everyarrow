package com.everyarrow.dittoe.utility;

import com.everyarrow.dittoe.pipelines.execution.PipelineExecutionStats;
import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;

public class DataInsertionObserver {
    private boolean recordInserted = false;
    private long rowsWritten = 0;
    private long rowsErrored = 0;
    private PipelineExecutionStats stats;
    private Integer errorCountThreshold;

    public void recordInserted() {
        recordInserted(1);
    }

    public synchronized void recordInserted(long count) {
        if (count < 0) throw new IllegalArgumentException("Written rows must be non-negative");
        long total = Math.addExact(this.rowsWritten, count);
        if (count > 0) {
            this.recordInserted = true;
        }
        this.rowsWritten = total;
        if (stats != null) {
            stats.incrementRowsWritten(count);
        }
    }

    public void recordErrored() throws ExecutionException {
        recordErrored(1);
    }

    public synchronized void recordErrored(long count) throws ExecutionException {
        if (count < 0) throw new IllegalArgumentException("Errored rows must be non-negative");
        this.rowsErrored = Math.addExact(this.rowsErrored, count);
        if (stats != null) {
            stats.incrementErrorRowCount(count);
        }
        checkErrorThreshold();
    }

    public boolean isRecordInserted() {
        return recordInserted;
    }

    public synchronized long getRowsWritten() {
        return rowsWritten;
    }

    public synchronized long getRowsErrored() {
        return rowsErrored;
    }

    public void setStats(PipelineExecutionStats stats) {
        this.stats = stats;
    }

    public Integer getErrorCountThreshold() {
        return errorCountThreshold;
    }

    public void setErrorCountThreshold(Integer errorCountThreshold) {
        this.errorCountThreshold = errorCountThreshold;
    }

    private void checkErrorThreshold() throws ExecutionException {
        if (this.errorCountThreshold != null && this.rowsErrored > this.errorCountThreshold) {
            throw new ExecutionException(
                String.format("Pipeline failed: Error count threshold exceeded. Threshold: %d",
                    this.errorCountThreshold)
            );
        }
    }
}
