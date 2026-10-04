package com.everyarrow.dittoe.swarm.runner.instrumentation;

public class Task {
    private final String instrumentationId;
    private String executionId;

    public Task(String instrumentationId, String executionId) {
        this.instrumentationId = instrumentationId;
        this.executionId = executionId;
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
