package com.everyarrow.eventengine.plugins.console.domain.logs;

/**
 * Listener interface for handling pipeline status update events.
 */
public interface PipelineStatusUpdateListener {
    /**
     * Called when a pipeline has a status update.
     *
     * @param key    the pipeline execution key.
     * @param status the updated status.
     */
    void onPipelineStatusUpdate(PipelineExecutionKey key, String status);
}
