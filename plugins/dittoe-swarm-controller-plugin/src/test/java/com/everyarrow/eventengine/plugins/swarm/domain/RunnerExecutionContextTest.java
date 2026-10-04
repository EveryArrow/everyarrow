package com.everyarrow.eventengine.plugins.swarm.domain;

import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RunnerExecutionContextTest {

    @AfterEach
    void resetEnvironment() {
        Environment.reset();
    }

    @Test
    void requestCanSelectEc2WhileDockerIsAlsoConfigured() {
        Environment.put("SWARM_RUNNER_PROVIDER", "DOCKER");
        Environment.put("SWARM_DOCKER_RUNNER_ID", "docker-pool");
        Environment.put("SWARM_EC2_AMI_ID", "ami-123");
        Environment.put("SWARM_EC2_SECURITY_GROUP", "sg-123");
        Environment.put("EVERYARROW_RELEASE_VERSION", "0.6.4");
        Environment.put("DITTOE_RUNNER_ARTIFACT_SHA256", "abc123");
        JsonObject params = new JsonObject();
        params.addProperty("runner_provider", "EC2");

        RunnerExecutionContext context =
                RunnerExecutionContext.resolve(params, Environment.getInstance());

        assertEquals(RunnerExecutionContext.Provider.EC2, context.provider());
        assertEquals("ami-123", context.runtimeReference());
        assertEquals("0.6.4", context.runnerRelease());
        assertEquals("abc123", context.artifactSha256());
    }

    @Test
    void continuationUsesThePersistedExecutionSnapshot() {
        Environment.put("SWARM_RUNNER_PROVIDER", "EC2");
        Environment.put("SWARM_EC2_AMI_ID", "ami-new");
        Environment.put("SWARM_EC2_SECURITY_GROUP", "sg-123");
        JsonObject persisted = new JsonObject();
        persisted.addProperty("provider", "EC2");
        persisted.addProperty("ami_id", "ami-original");
        persisted.addProperty("runner_release", "0.6.4");
        persisted.addProperty("artifact_sha256", "original-digest");
        JsonObject params = new JsonObject();
        params.add("execution_context", persisted);

        RunnerExecutionContext context =
                RunnerExecutionContext.resolve(params, Environment.getInstance());

        assertEquals("ami-original", context.runtimeReference());
        assertEquals("original-digest", context.artifactSha256());
    }

    @Test
    void continuationCannotSwitchProvider() {
        Environment.put("SWARM_RUNNER_PROVIDER", "DOCKER");
        Environment.put("SWARM_DOCKER_RUNNER_ID", "docker-pool");
        JsonObject persisted = new JsonObject();
        persisted.addProperty("provider", "DOCKER");
        persisted.addProperty("runner_pool_id", "docker-pool");
        JsonObject params = new JsonObject();
        params.addProperty("runner_provider", "EC2");
        params.add("execution_context", persisted);

        assertThrows(
                IllegalArgumentException.class,
                () -> RunnerExecutionContext.resolve(params, Environment.getInstance()));
    }
}
