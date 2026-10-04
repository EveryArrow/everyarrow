package com.everyarrow.dittoe.swarm.runner.config;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigTest {
    private final Gson gson = new Gson();

    @Test
    void defaultDeploymentShutdownAllowanceIncludesAllBoundedCleanup() {
        Config config = gson.fromJson("{}", Config.class);

        assertEquals(380, config.getDeploymentShutdownAllowanceSeconds());
        assertEquals(32_768, config.getDiagnosticTailCharacters());
        assertEquals(7, config.getRunnerArtifactRetentionDays());
        assertEquals(20, config.getRunnerArtifactRetentionCount());
    }

    @Test
    void deploymentShutdownAllowanceDerivesFromConfiguredPolicy() {
        Config config = gson.fromJson("""
                {
                  "shutdownGraceSeconds": 10,
                  "shutdownTerminationWaitSeconds": 2,
                  "processForcedTerminationWaitSeconds": 3,
                  "processStreamJoinWaitSeconds": 4
                }
                """, Config.class);

        assertEquals(32, config.getDeploymentShutdownAllowanceSeconds());
    }
}
