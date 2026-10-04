package com.everyarrow.dittoe.swarm.runner.retirement;

import com.everyarrow.dittoe.swarm.runner.config.ProviderType;
import com.everyarrow.dittoe.swarm.runner.lifecycle.RunnerLifecycle;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RunnerRetirementPolicyTest {
    @Test
    void dockerReturnsToCapacityAfterCommonLifecycleOutcomes() {
        assertCommonOutcomes(
                RunnerRetirementPolicy.forProvider(DOCKER, () -> { }),
                RunnerRetirementPolicy.Decision.RETURN_TO_CAPACITY);
    }

    @Test
    void ec2DrainsAndRetiresAfterCommonLifecycleOutcomes() throws Exception {
        AtomicInteger retirements = new AtomicInteger();
        RunnerRetirementPolicy policy = RunnerRetirementPolicy.forProvider(EC2, retirements::incrementAndGet);

        assertCommonOutcomes(policy, RunnerRetirementPolicy.Decision.DRAIN_AND_RETIRE);
        policy.completeDrain();

        assertEquals(1, retirements.get());
    }

    @Test
    void bothProvidersQuarantineWhenCleanupIsUnconfirmed() {
        assertEquals(RunnerRetirementPolicy.Decision.QUARANTINE,
                RunnerRetirementPolicy.forProvider(DOCKER, () -> { }).afterDurableOutcome(false));
        assertEquals(RunnerRetirementPolicy.Decision.QUARANTINE,
                RunnerRetirementPolicy.forProvider(EC2, () -> { }).afterDurableOutcome(false));
    }

    @Test
    void bothProvidersUseTheCommonLifecycleDrain() throws Exception {
        for (ProviderType provider : List.of(DOCKER, EC2)) {
            AtomicInteger retirements = new AtomicInteger();
            RunnerRetirementPolicy policy = RunnerRetirementPolicy.forProvider(
                    provider, retirements::incrementAndGet);
            RunnerLifecycle lifecycle = new RunnerLifecycle(
                    Duration.ofMillis(20), Duration.ofMillis(20), ignored -> { });

            RunnerLifecycle.Snapshot result = lifecycle.requestDrain(
                    "test", () -> { }, () -> { }, policy::completeDrain).get(1, TimeUnit.SECONDS);

            assertEquals(RunnerLifecycle.State.TERMINATED, result.state());
            assertEquals(provider == EC2 ? 1 : 0, retirements.get());
        }
    }

    @Test
    void ownershipMustMatchConfiguredProviderAndLifetime() {
        RunnerRetirementPolicy docker = RunnerRetirementPolicy.forProvider(DOCKER, () -> { });
        RunnerRetirementPolicy ec2 = RunnerRetirementPolicy.forProvider(EC2, () -> { });

        docker.validateExecutionOwnership("DOCKER", false);
        ec2.validateExecutionOwnership("EC2", true);
        assertThrows(IllegalArgumentException.class,
                () -> docker.validateExecutionOwnership("EC2", true));
        assertThrows(IllegalArgumentException.class,
                () -> ec2.validateExecutionOwnership("EC2", false));
    }

    @Test
    void unsupportedSurfacesFailExplicitly() {
        assertThrows(IllegalArgumentException.class,
                () -> RunnerRetirementPolicy.forProvider(ProviderType.AZURE, () -> { }));
        assertThrows(IllegalArgumentException.class,
                () -> RunnerRetirementPolicy.forProvider(ProviderType.GCP, () -> { }));
    }

    private static void assertCommonOutcomes(
            RunnerRetirementPolicy policy,
            RunnerRetirementPolicy.Decision expectedDecision) {
        for (RunnerLifecycle.State outcome : List.of(
                RunnerLifecycle.State.COMPLETED,
                RunnerLifecycle.State.FAILED,
                RunnerLifecycle.State.TIMED_OUT)) {
            RunnerLifecycle lifecycle = new RunnerLifecycle(
                    Duration.ofMillis(20), Duration.ofMillis(20), ignored -> { });
            String attempt = "attempt-" + outcome;
            lifecycle.claim(attempt);
            lifecycle.markRunning(attempt);
            if (outcome == RunnerLifecycle.State.TIMED_OUT) {
                lifecycle.timeoutWork(attempt, "deadline");
                lifecycle.completeWork(attempt, false);
            } else {
                lifecycle.completeWork(attempt, outcome == RunnerLifecycle.State.COMPLETED);
            }

            assertEquals(outcome, lifecycle.snapshot().lastWorkState());
            assertEquals(expectedDecision, policy.afterDurableOutcome(true), outcome.name());
        }
    }

    private static final ProviderType DOCKER = ProviderType.DOCKER;
    private static final ProviderType EC2 = ProviderType.EC2;
}
