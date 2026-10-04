package com.everyarrow.eventengine.plugins.console.domain.logs;

/**
 * Listener interface for receiving real-time log events from SocketAppender via TCP.
 * Implementations receive log events as they arrive from runner instances.
 */
public interface LogEventListener {
    /**
     * Called when a new log event is received from a runner instance.
     *
     * @param orchestrationId     the orchestration (group) ID
     * @param groupExecutionId    the group execution ID
     * @param pipelineMetadataId  the pipeline metadata ID
     * @param pipelineExecutionId the pipeline execution ID
     * @param logMessage          the formatted log message
     */
    void onLogEvent(String orchestrationId, String groupExecutionId,
                   String pipelineMetadataId, String pipelineExecutionId,
                   String logMessage);
}
