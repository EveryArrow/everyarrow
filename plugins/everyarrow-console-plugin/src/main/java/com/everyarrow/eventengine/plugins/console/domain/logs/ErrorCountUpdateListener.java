package com.everyarrow.eventengine.plugins.console.domain.logs;

/**
 * Interface for handling error count update events.
 */
public interface ErrorCountUpdateListener {
    /**
     * Called when an error count update is received for a pipeline.
     *
     * @param key        the pipeline execution key.
     * @param errorCount the current error count.
     */
    void onErrorCountUpdate(PipelineExecutionKey key, int errorCount);
}
