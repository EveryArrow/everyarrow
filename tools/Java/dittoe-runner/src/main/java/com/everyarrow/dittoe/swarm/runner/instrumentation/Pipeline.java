package com.everyarrow.dittoe.swarm.runner.instrumentation;

import java.util.HashMap;
import java.util.Map;

public final class Pipeline {
    private final Map<String, Task> taskMap = new HashMap<>();
    private final String metadataId;
    private final String instrumentationId;
    private String executionId;

    public Pipeline(String metadataId, String instrumentationId, String executionId) {
        this.metadataId = metadataId;
        this.instrumentationId = instrumentationId;
        this.executionId = executionId;
    }

    public Pipeline(String metadataId,
                    String instrumentationId) {
        this.metadataId = metadataId;
        this.instrumentationId = instrumentationId;
        this.executionId = null;
    }

    public Map<String, Task> getTasks() {
        return taskMap;
    }

    public String getMetadataId() {
        return metadataId;
    }

    public String getInstrumentationId() {
        return instrumentationId;
    }

    public String getExecutionId() {
        return executionId;
    }

    public void setExecutionId(String executionId) {
        this.executionId = executionId;
    }
}