package com.everyarrow.eventengine.plugins.console.domain.logs;

/**
 * Represents a unique key for a pipeline execution by combining pipelineGroupExecutionId, pipelineMetadataId and pipelineExecutionId.
 */
public record PipelineExecutionKey(String pipelineGroupExecutionId, String pipelineMetadataId,
                                   String pipelineExecutionId) {
    @Override
    public String toString() {
        return "PipelineExecutionKey{" +
                "pipelineGroupExecutionId='" + pipelineGroupExecutionId + '\'' +
                ", pipelineMetadataId='" + pipelineMetadataId + '\'' +
                ", pipelineExecutionId='" + pipelineExecutionId + '\'' +
                '}';
    }
}
