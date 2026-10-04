package com.everyarrow.eventengine.plugins.swarm.domain;

import java.util.Objects;
import java.util.function.IntSupplier;

/** Provisions one explicitly owned short-lived EC2 runner. */
final class Ec2RunnerCapacityAdapter implements RunnerCapacityAdapter {
    @FunctionalInterface
    interface Launcher {
        String launch(String pipelineMetadataId, String pipelineName, String amiId) throws Exception;
    }

    private final IntSupplier activeCount;
    private final Launcher launcher;

    Ec2RunnerCapacityAdapter(IntSupplier activeCount, Launcher launcher) {
        this.activeCount = Objects.requireNonNull(activeCount, "activeCount");
        this.launcher = Objects.requireNonNull(launcher, "launcher");
    }

    @Override
    public RunnerExecutionContext.Provider provider() {
        return RunnerExecutionContext.Provider.EC2;
    }

    @Override
    public int activeCount() {
        return activeCount.getAsInt();
    }

    @Override
    public Capacity acquire(Request request) throws Exception {
        return new Capacity(
                launcher.launch(request.pipelineMetadataId(), request.pipelineName(), request.runtimeReference()),
                true);
    }
}
