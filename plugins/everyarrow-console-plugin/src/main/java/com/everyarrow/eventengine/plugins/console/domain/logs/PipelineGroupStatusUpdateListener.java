package com.everyarrow.eventengine.plugins.console.domain.logs;

/**
 * Listener interface for handling pipeline group status update events.
 */
public interface PipelineGroupStatusUpdateListener {
    /**
     * Called when a pipeline group has a status update.
     *
     * @param groupExecutionId the pipeline group execution id.
     * @param status          the updated status.
     */
    void onPipelineGroupStatusUpdate(String groupExecutionId, String status);
}
