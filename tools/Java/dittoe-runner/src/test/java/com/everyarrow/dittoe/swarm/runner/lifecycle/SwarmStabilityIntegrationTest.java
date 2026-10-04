package com.everyarrow.dittoe.swarm.runner.lifecycle;

import com.everyarrow.dittoe.swarm.runner.config.ProviderType;
import com.everyarrow.dittoe.swarm.runner.retirement.RunnerRetirementPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Recipe 6 acceptance tests. Known regressions are deliberately not disabled. */
class SwarmStabilityIntegrationTest {
    @TempDir Path directory;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-06T00:00:00Z"), ZoneOffset.UTC);
    // Fake canonical admission response; real database CAS is a separate integration gate.
    private final Set<String> admitted = ConcurrentHashMap.newKeySet();

    private RunnerLifecycle worker(String name) {
        RunnerLifecycleFileJournal journal = new RunnerLifecycleFileJournal(directory.resolve(name + ".json"));
        return new RunnerLifecycle(Duration.ZERO, Duration.ZERO, journal, Runnable::run,
                CLOCK, journal.readBlockedAttemptId());
    }

    @Test
    void cleanupQuarantineBlocksFurtherAdmission() throws Exception {
        RunnerLifecycle lifecycle = worker("quarantine");
        lifecycle.quarantine("Child cleanup could not be confirmed");
        assertTrue(lifecycle.isDrainRequested());
        assertNotEquals(RunnerLifecycle.ClaimResult.ACCEPTED,
                lifecycle.claimForExecution("new-attempt", () -> {
                    fail("Quarantine must not reach canonical admission");
                    return true;
                }));
    }

    @Test
    void twoPoolWorkersMustNotAcceptTheSameAttemptConcurrently() throws Exception {
        RunnerLifecycle first = worker("replica-1");
        RunnerLifecycle second = worker("replica-2");
        assertEquals(RunnerLifecycle.ClaimResult.ACCEPTED, first.claimForExecution("attempt-a", () -> admitted.add("attempt-a")));
        // Models delivery of a duplicate command to another consumer of the same pool queue.
        assertNotEquals(RunnerLifecycle.ClaimResult.ACCEPTED, second.claimForExecution("attempt-a", () -> admitted.add("attempt-a")),
                "Runner-local journals alone do not arbitrate shared-pool execution ownership (#99)");
    }

    @Test
    void completedAttemptMustRemainBlockedAfterInterveningWorkAndRestart() throws Exception {
        RunnerLifecycle first = worker("replica");
        first.claimForExecution("attempt-a", () -> admitted.add("attempt-a"));
        first.completeWork("attempt-a", true);
        first.claimForExecution("attempt-b", () -> admitted.add("attempt-b"));
        first.completeWork("attempt-b", true);
        RunnerLifecycle restarted = worker("replica");
        assertNotEquals(RunnerLifecycle.ClaimResult.ACCEPTED, restarted.claimForExecution("attempt-a", () -> admitted.add("attempt-a")),
                "An old attempt must not become executable just because lastWorkId changed (#99)");
    }

    @Test
    void lostAdmissionResponseCannotLaunchOrRetryTheAttempt() throws Exception {
        RunnerLifecycle lifecycle = worker("ambiguous");
        assertThrows(java.io.IOException.class, () -> lifecycle.claimForExecution("attempt-a", () -> {
            admitted.add("attempt-a");
            throw new java.io.IOException("response lost after commit");
        }));
        assertNull(lifecycle.snapshot().workId());
        assertEquals(RunnerLifecycle.ClaimResult.DUPLICATE,
                worker("other-replica").claimForExecution("attempt-a", () -> admitted.add("attempt-a")));
    }

    @Test
    void unreadableRecoveryEvidenceMustNotBecomeAnEmptyHistory() throws Exception {
        Path path = directory.resolve("corrupt.json");
        Files.writeString(path, "{incomplete");
        RunnerLifecycleFileJournal journal = new RunnerLifecycleFileJournal(path);
        assertThrows(IllegalStateException.class, journal::readBlockedAttemptId,
                "Corrupt recovery state requires quarantine, not fresh acceptance (#99)");
    }

    @Test
    void confirmedTimeoutCleanupAllowsTheNextAttemptToReachRunning() {
        RunnerLifecycle worker = worker("reusable");
        worker.claim("timed-out-attempt");
        worker.markRunning("timed-out-attempt");
        worker.registerTermination("timed-out-attempt", () -> { });
        worker.timeoutWork("timed-out-attempt", "deadline");
        worker.completeWork("timed-out-attempt", false);
        assertEquals(RunnerLifecycle.ClaimResult.ACCEPTED, worker.claim("next-attempt"));
        worker.markRunning("next-attempt");
        assertEquals(RunnerLifecycle.State.RUNNING, worker.snapshot().state(),
                "Timeout state must not leak into the next Docker execution (#100)");
    }

    @Test
    void providerRetirementSharesCleanupGateWithoutRealInfrastructure() throws Exception {
        for (ProviderType provider : new ProviderType[]{ProviderType.DOCKER, ProviderType.EC2}) {
            AtomicInteger retirements = new AtomicInteger();
            RunnerRetirementPolicy policy = RunnerRetirementPolicy.forProvider(provider, retirements::incrementAndGet);
            policy.validateExecutionOwnership(provider.name(), provider == ProviderType.EC2);
            assertEquals(RunnerRetirementPolicy.Decision.QUARANTINE, policy.afterDurableOutcome(false));
            RunnerLifecycle lifecycle = worker(provider.name());
            lifecycle.claim("attempt");
            lifecycle.markRunning("attempt");
            lifecycle.registerTermination("attempt", () -> lifecycle.completeWork("attempt", false));
            assertEquals(RunnerLifecycle.State.TERMINATED,
                    lifecycle.requestDrain("operator stop", () -> { }, () -> { }, policy::completeDrain)
                            .get().state());
            assertEquals(provider == ProviderType.EC2 ? 1 : 0, retirements.get());
            assertFalse(lifecycle.tryClaim("late-work"));
        }
    }
}
