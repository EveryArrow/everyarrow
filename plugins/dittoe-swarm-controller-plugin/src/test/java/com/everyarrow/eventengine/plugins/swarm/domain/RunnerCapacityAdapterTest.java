package com.everyarrow.eventengine.plugins.swarm.domain;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunnerCapacityAdapterTest {
    @Test
    void dockerUsesExistingReusableCapacity() throws Exception {
        RunnerCapacityAdapter adapter = new DockerRunnerCapacityAdapter(() -> 2);

        RunnerCapacityAdapter.Capacity capacity = adapter.acquire(
                new RunnerCapacityAdapter.Request("docker-pool", "pipeline-1", "Pipeline One"));

        assertEquals(RunnerExecutionContext.Provider.DOCKER, adapter.provider());
        assertEquals(2, adapter.activeCount());
        assertEquals("docker-pool", capacity.instanceId());
        assertFalse(capacity.shortLived());
    }

    @Test
    void ec2ProvisionsOneExplicitlyOwnedShortLivedRunner() throws Exception {
        AtomicInteger launches = new AtomicInteger();
        RunnerCapacityAdapter adapter = new Ec2RunnerCapacityAdapter(
                () -> 1,
                (metadataId, pipelineName, amiId) -> {
                    launches.incrementAndGet();
                    assertEquals("pipeline-2", metadataId);
                    assertEquals("ami-123", amiId);
                    return "i-owned-123";
                });

        RunnerCapacityAdapter.Capacity capacity = adapter.acquire(
                new RunnerCapacityAdapter.Request("ami-123", "pipeline-2", "Pipeline Two"));

        assertEquals(RunnerExecutionContext.Provider.EC2, adapter.provider());
        assertEquals(1, adapter.activeCount());
        assertEquals(1, launches.get());
        assertEquals("i-owned-123", capacity.instanceId());
        assertTrue(capacity.shortLived());
    }

    @Test
    void capacityWithoutIdentityFailsExplicitly() {
        RunnerCapacityAdapter adapter = new Ec2RunnerCapacityAdapter(() -> 0, (metadataId, name, ami) -> null);

        assertThrows(IllegalStateException.class, () -> adapter.acquire(
                new RunnerCapacityAdapter.Request("ami-123", "pipeline-3", "Pipeline Three")));
    }
}
