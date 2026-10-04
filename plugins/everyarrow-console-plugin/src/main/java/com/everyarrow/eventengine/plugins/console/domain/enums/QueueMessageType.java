package com.everyarrow.eventengine.plugins.console.domain.enums;

/**
 * Enum representing the types of messages used in the logging system.
 */
public enum QueueMessageType {
    pipeline_logs,
    update_pipeline_status,
    update_pipeline_group_status,
    pipeline_error_count;
}
