package com.everyarrow.dittoe.pipelines.execution;

/** Test fixture for data-path tests; production constructors retain installation admission. */
public final class PipelineTestSupport {
    private PipelineTestSupport() { }
    public static void run(String[] args) throws Exception {
        new PipelineRunApplication(scope -> { }).run(args);
    }
}
