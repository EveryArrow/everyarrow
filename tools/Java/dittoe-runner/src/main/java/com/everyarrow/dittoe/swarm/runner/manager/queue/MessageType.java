package com.everyarrow.dittoe.swarm.runner.manager.queue;

/**
 * Represents a message type for an SQS message.
 */
public enum MessageType {
    run_pipeline,
    pipeline_completed,
    terminate_instance,
    heartbeat,
    pipeline_logs,
    pipeline_error_count
}
