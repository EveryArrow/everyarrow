package com.everyarrow.dittoe.swarm.runner.lifecycle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RunnerLifecycleTest {
    @TempDir
    Path tempDir;

    @Test
    void idleDrainStopsAcceptingCleansUpAndTerminates() throws Exception {
        List<RunnerLifecycle.Snapshot> snapshots = new CopyOnWriteArrayList<>();
        RunnerLifecycle lifecycle = lifecycle(Duration.ofSeconds(1), snapshots);
        AtomicInteger stops = new AtomicInteger();
        AtomicInteger cleanups = new AtomicInteger();
        AtomicInteger terminations = new AtomicInteger();

        RunnerLifecycle.Snapshot result = lifecycle.requestDrain(
                        "test",
                        stops::incrementAndGet,
                        cleanups::incrementAndGet,
                        terminations::incrementAndGet)
                .get(2, TimeUnit.SECONDS);

        assertEquals(RunnerLifecycle.State.TERMINATED, result.state());
        assertEquals(1, stops.get());
        assertEquals(1, cleanups.get());
        assertEquals(1, terminations.get());
        assertFalse(lifecycle.tryClaim("late-work"));
        assertTrue(snapshots.stream().anyMatch(snapshot -> snapshot.state() == RunnerLifecycle.State.DRAINING));
    }

    @Test
    void runningWorkCanCompleteInsideGracePeriod() throws Exception {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofSeconds(1), new CopyOnWriteArrayList<>());
        AtomicInteger forcedTerminations = new AtomicInteger();
        assertTrue(lifecycle.tryClaim("pipeline-1"));
        lifecycle.markRunning("pipeline-1");
        lifecycle.registerTermination("pipeline-1", forcedTerminations::incrementAndGet);

        var drain = lifecycle.requestDrain("test", () -> {
        }, () -> {
        }, () -> {
        });
        lifecycle.completeWork("pipeline-1", true);
        RunnerLifecycle.Snapshot result = drain.get(2, TimeUnit.SECONDS);

        assertEquals(RunnerLifecycle.State.TERMINATED, result.state());
        assertEquals(RunnerLifecycle.State.COMPLETED, result.lastWorkState());
        assertEquals(0, forcedTerminations.get());
    }

    @Test
    void failedWorkRecordsFailureAndReturnsToAccepting() {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofSeconds(1), new CopyOnWriteArrayList<>());
        assertTrue(lifecycle.tryClaim("pipeline-1"));
        lifecycle.markRunning("pipeline-1");

        lifecycle.completeWork("pipeline-1", false);

        assertEquals(RunnerLifecycle.State.ACCEPTING, lifecycle.snapshot().state());
        assertEquals(RunnerLifecycle.State.FAILED, lifecycle.snapshot().lastWorkState());
        assertTrue(lifecycle.tryClaim("pipeline-2"));
    }

    @Test
    void brokerConnectivityUsesTheExistingLifecycleSnapshot() {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofSeconds(1), new CopyOnWriteArrayList<>());

        assertEquals(RunnerLifecycle.ConnectionState.STARTING, lifecycle.snapshot().connectionState());
        lifecycle.markConnected();
        assertEquals(RunnerLifecycle.ConnectionState.CONNECTED, lifecycle.snapshot().connectionState());
        lifecycle.markDisconnected();
        assertEquals(RunnerLifecycle.ConnectionState.DISCONNECTED, lifecycle.snapshot().connectionState());
    }

    @Test
    void duplicateAttemptIsRejectedAfterCompletion() {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofSeconds(1), new CopyOnWriteArrayList<>());
        assertEquals(RunnerLifecycle.ClaimResult.ACCEPTED, lifecycle.claim("attempt-1"));
        lifecycle.markRunning("attempt-1");
        lifecycle.completeWork("attempt-1", true);

        assertEquals(RunnerLifecycle.ClaimResult.DUPLICATE, lifecycle.claim("attempt-1"));
        assertEquals(RunnerLifecycle.ClaimResult.ACCEPTED, lifecycle.claim("attempt-2"));
    }

    @Test
    void executionDeadlineUsesExistingLifecycleTimeoutState() {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofSeconds(1), new CopyOnWriteArrayList<>());
        assertEquals(RunnerLifecycle.ClaimResult.ACCEPTED, lifecycle.claim("attempt-deadline"));
        lifecycle.markRunning("attempt-deadline");
        AtomicBoolean terminated = new AtomicBoolean();
        lifecycle.registerTermination("attempt-deadline", () -> terminated.set(true));

        assertTrue(lifecycle.timeoutWork("attempt-deadline", "execution deadline expired"));
        assertTrue(lifecycle.timeoutWork("attempt-deadline", "duplicate timeout"));

        assertTrue(terminated.get());
        assertEquals(RunnerLifecycle.State.TIMED_OUT, lifecycle.snapshot().state());
        assertEquals("execution deadline expired", lifecycle.snapshot().error());
    }

    @Test
    void recoveredInterruptedAttemptCannotBeReplayed() {
        RunnerLifecycle lifecycle = new RunnerLifecycle(
                Duration.ofSeconds(1), Duration.ofSeconds(1), ignored -> { }, "attempt-crashed");

        assertEquals(RunnerLifecycle.ClaimResult.DUPLICATE, lifecycle.claim("attempt-crashed"));
        assertEquals(RunnerLifecycle.ClaimResult.ACCEPTED, lifecycle.claim("attempt-new"));
    }

    @Test
    void failedDurableClaimDoesNotLaunchOrOccupyRunner() {
        RunnerLifecycle lifecycle = new RunnerLifecycle(
                Duration.ofSeconds(1), Duration.ofSeconds(1), snapshot -> {
                    if (snapshot.state() == RunnerLifecycle.State.CLAIMING) {
                        throw new IllegalStateException("disk unavailable");
                    }
                });

        assertThrows(IllegalStateException.class, () -> lifecycle.claim("attempt-1"));
        assertEquals(RunnerLifecycle.State.ACCEPTING, lifecycle.snapshot().state());
        assertNull(lifecycle.snapshot().workId());
    }

    @Test
    void runningWorkIsTerminatedAndRecordedWhenGraceExpires() throws Exception {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofMillis(20), new CopyOnWriteArrayList<>());
        AtomicInteger forcedTerminations = new AtomicInteger();
        assertTrue(lifecycle.tryClaim("pipeline-1"));
        lifecycle.markRunning("pipeline-1");
        lifecycle.registerTermination("pipeline-1", () -> {
            forcedTerminations.incrementAndGet();
            lifecycle.completeWork("pipeline-1", false);
        });

        RunnerLifecycle.Snapshot result = lifecycle.requestDrain("test", () -> {
                }, () -> {
                }, () -> {
                })
                .get(2, TimeUnit.SECONDS);

        assertEquals(RunnerLifecycle.State.TERMINATED, result.state());
        assertEquals(RunnerLifecycle.State.TIMED_OUT, result.lastWorkState());
        assertTrue(result.error().contains("Shutdown grace period expired"));
        assertEquals(1, forcedTerminations.get());
    }

    @Test
    void claimThatNeverStartsTimesOutDeterministically() throws Exception {
        RunnerLifecycle lifecycle = new RunnerLifecycle(
                Duration.ofMillis(20),
                Duration.ofMillis(20),
                ignored -> {
                });
        assertTrue(lifecycle.tryClaim("pipeline-claim"));

        AtomicInteger retirements = new AtomicInteger();
        RunnerLifecycle.Snapshot result = lifecycle.requestDrain("test", () -> {
                }, () -> {
                }, retirements::incrementAndGet)
                .get(2, TimeUnit.SECONDS);

        assertEquals(RunnerLifecycle.State.FAILED, result.state());
        assertEquals(RunnerLifecycle.State.TIMED_OUT, result.lastWorkState());
        assertEquals(0, retirements.get());
        assertTrue(result.error().contains("retirement skipped"));
        assertFalse(lifecycle.tryClaim("new-work"));
    }

    @Test
    void repeatedDrainSignalsShareOneExecution() throws Exception {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofSeconds(1), new CopyOnWriteArrayList<>());
        AtomicInteger stops = new AtomicInteger();

        var first = lifecycle.requestDrain("first", stops::incrementAndGet, () -> {
        }, () -> {
        });
        var second = lifecycle.requestDrain("second", stops::incrementAndGet, () -> {
        }, () -> {
        });

        assertSame(first, second);
        first.get(2, TimeUnit.SECONDS);
        assertEquals(1, stops.get());
        assertEquals("first", lifecycle.snapshot().drainReason());
    }

    @Test
    void cleanupFailureIsVisibleInFinalState() throws Exception {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofSeconds(1), new CopyOnWriteArrayList<>());
        AtomicInteger retirements = new AtomicInteger();

        RunnerLifecycle.Snapshot result = lifecycle.requestDrain("test", () -> {
                }, () -> {
                    throw new IllegalStateException("JMS close failed");
                }, retirements::incrementAndGet)
                .get(2, TimeUnit.SECONDS);

        assertEquals(RunnerLifecycle.State.FAILED, result.state());
        assertTrue(result.error().contains("JMS close failed"));
        assertTrue(result.error().contains("retirement skipped"));
        assertEquals(0, retirements.get());
    }

    @Test
    void activeWorkTerminationFailureSkipsRunnerRetirement() throws Exception {
        RunnerLifecycle lifecycle = lifecycle(Duration.ofMillis(20), new CopyOnWriteArrayList<>());
        AtomicInteger retirements = new AtomicInteger();
        assertTrue(lifecycle.tryClaim("pipeline-1"));
        lifecycle.markRunning("pipeline-1");
        lifecycle.registerTermination("pipeline-1", () -> {
            lifecycle.completeWork("pipeline-1", false);
            throw new IllegalStateException("process termination failed");
        });

        RunnerLifecycle.Snapshot result = lifecycle.requestDrain(
                        "test", () -> { }, () -> { }, retirements::incrementAndGet)
                .get(2, TimeUnit.SECONDS);

        assertEquals(RunnerLifecycle.State.FAILED, result.state());
        assertTrue(result.error().contains("process termination failed"));
        assertTrue(result.error().contains("retirement skipped"));
        assertEquals(0, retirements.get());
    }

    @Test
    void fileJournalPersistsLatestSnapshot() throws Exception {
        Path journalPath = tempDir.resolve("dittoe-runner-lifecycle.json");
        RunnerLifecycle lifecycle = new RunnerLifecycle(
                Duration.ofSeconds(1),
                Duration.ofSeconds(1),
                new RunnerLifecycleFileJournal(journalPath));

        assertTrue(lifecycle.tryClaim("pipeline-1"));

        String json = Files.readString(journalPath);
        assertTrue(json.contains("\"state\": \"CLAIMING\""));
        assertTrue(json.contains("\"workId\": \"pipeline-1\""));
    }

    @Test
    void fileJournalRestoresInterruptedAttemptAsBlocked() throws Exception {
        Path journalPath = tempDir.resolve("dittoe-runner-lifecycle.json");
        RunnerLifecycleFileJournal journal = new RunnerLifecycleFileJournal(journalPath);
        RunnerLifecycle lifecycle = new RunnerLifecycle(
                Duration.ofSeconds(1), Duration.ofSeconds(1), journal);
        assertTrue(lifecycle.tryClaim("attempt-crashed"));

        assertEquals("attempt-crashed", journal.readBlockedAttemptId());
    }

    private static RunnerLifecycle lifecycle(
            Duration gracePeriod,
            List<RunnerLifecycle.Snapshot> snapshots) {
        return new RunnerLifecycle(gracePeriod, Duration.ofSeconds(1), snapshots::add);
    }
}
