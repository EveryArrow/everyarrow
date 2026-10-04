package com.everyarrow.eventengine.plugins.swarm.domain;

import java.util.Objects;
import java.util.function.IntSupplier;

/** Dispatches work to one already-provisioned reusable Docker runner pool. */
final class DockerRunnerCapacityAdapter implements RunnerCapacityAdapter {
    private final IntSupplier activeCount;

    DockerRunnerCapacityAdapter(IntSupplier activeCount) {
        this.activeCount = Objects.requireNonNull(activeCount, "activeCount");
    }

    @Override
    public RunnerExecutionContext.Provider provider() {
        return RunnerExecutionContext.Provider.DOCKER;
    }

    @Override
    public int activeCount() {
        return activeCount.getAsInt();
    }

    @Override
    public Capacity acquire(Request request) {
        return new Capacity(request.runtimeReference(), false);
    }
}
