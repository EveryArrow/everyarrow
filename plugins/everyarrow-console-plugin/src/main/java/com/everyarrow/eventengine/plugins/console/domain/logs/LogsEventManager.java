package com.everyarrow.eventengine.plugins.console.domain.logs;

import java.util.ArrayList;
import java.util.List;

/**
 * Manages pipeline status events by allowing multiple listeners to be registered.
 * Listeners can receive events when pipeline status updates, group status updates, or error counts change.
 */
public class LogsEventManager {
    private final List<PipelineStatusUpdateListener> pipelineStatusUpdateListeners = new ArrayList<>();
    private final List<PipelineGroupStatusUpdateListener> pipelineGroupStatusUpdateListeners = new ArrayList<>();
    private final List<ErrorCountUpdateListener> errorCountUpdateListeners = new ArrayList<>();

    /**
     * Registers a listener for pipeline status update events.
     *
     * @param listener the listener to register.
     */
    public void addPipelineStatusUpdateListener(PipelineStatusUpdateListener listener) {
        pipelineStatusUpdateListeners.add(listener);
    }

    /**
     * Registers a listener for pipeline group status update events.
     *
     * @param listener the listener to register.
     */
    public void addPipelineGroupStatusUpdateListener(PipelineGroupStatusUpdateListener listener) {
        pipelineGroupStatusUpdateListeners.add(listener);
    }

    /**
     * Registers a listener for error count update events.
     *
     * @param listener the listener to register.
     */
    public void addErrorCountUpdateListener(ErrorCountUpdateListener listener) {
        errorCountUpdateListeners.add(listener);
    }

    /**
     * Fires an event to all registered pipeline status update listeners.
     *
     * @param key    the pipeline execution key.
     * @param status the updated status
     */
    public void firePipelineStatusUpdate(PipelineExecutionKey key, String status) {
        pipelineStatusUpdateListeners.forEach(listener -> listener.onPipelineStatusUpdate(key, status));
    }

    /**
     * Fires an event to all registered pipeline group status update listeners.
     *
     * @param groupExecutionId the pipeline group execution id.
     * @param pipelineStatus   the updated status
     */
    public void firePipelineGroupStatusUpdate(String groupExecutionId, String pipelineStatus) {
        pipelineGroupStatusUpdateListeners.forEach(listener -> listener.onPipelineGroupStatusUpdate(groupExecutionId, pipelineStatus));
    }

    /**
     * Fires an event to all registered error count update listeners.
     *
     * @param key        the pipeline execution key.
     * @param errorCount the current error count.
     */
    public void fireErrorCountUpdate(PipelineExecutionKey key, int errorCount) {
        errorCountUpdateListeners.forEach(listener -> listener.onErrorCountUpdate(key, errorCount));
    }
}
