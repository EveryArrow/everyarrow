package com.everyarrow.eventengine.plugins.swarm.domain;

/** Acquires capacity for one pipeline without owning its execution. */
interface RunnerCapacityAdapter {
    RunnerExecutionContext.Provider provider();

    int activeCount();

    Capacity acquire(Request request) throws Exception;

    record Request(String runtimeReference, String pipelineMetadataId, String pipelineName) {
    }

    record Capacity(String instanceId, boolean shortLived) {
        public Capacity {
            if (instanceId == null || instanceId.isBlank()) {
                throw new IllegalStateException("Runner capacity did not provide an instance identity");
            }
        }
    }
}
