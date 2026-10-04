package com.everyarrow.dittoe.swarm.runner.lifecycle;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Owns the runner's single-work-item lifecycle and coordinates idempotent drains.
 */
public final class RunnerLifecycle {
    private static final Logger logger = LoggerFactory.getLogger(RunnerLifecycle.class);

    public enum State {
        ACCEPTING,
        CLAIMING,
        RUNNING,
        DRAINING,
        COMPLETED,
        FAILED,
        TIMED_OUT,
        TERMINATED
    }

    public enum ClaimResult {
        ACCEPTED,
        DUPLICATE,
        UNAVAILABLE
    }

    public enum ConnectionState {
        STARTING,
        CONNECTED,
        DISCONNECTED
    }

    public record Snapshot(
            State state,
            State lastWorkState,
            String workId,
            String lastWorkId,
            boolean drainRequested,
            String drainReason,
            String error,
            ConnectionState connectionState,
            Instant updatedAt) {
    }

    @FunctionalInterface
    public interface Action {
        void run() throws Exception;
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition workFinished = lock.newCondition();
    private final Duration gracePeriod;
    private final Duration terminationWait;
    private final Consumer<Snapshot> journal;
    private final Executor drainExecutor;
    private final Clock clock;

    private State state = State.ACCEPTING;
    private State lastWorkState;
    private String workId;
    private String lastWorkId;
    private String timedOutWorkId;
    private String drainReason;
    private String error;
    private boolean drainRequested;
    private ConnectionState connectionState = ConnectionState.STARTING;
    private Action activeWorkTermination;
    private CompletableFuture<Snapshot> drainFuture;

    public RunnerLifecycle(
            Duration gracePeriod,
            Duration terminationWait,
            Consumer<Snapshot> journal) {
        this(gracePeriod, terminationWait, journal, null);
    }

    public RunnerLifecycle(
            Duration gracePeriod,
            Duration terminationWait,
            Consumer<Snapshot> journal,
            String recoveredAttemptId) {
        this(
                gracePeriod,
                terminationWait,
                journal,
                Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "dittoe-runner-drain");
                    thread.setDaemon(true);
                    return thread;
                }),
                Clock.systemUTC(),
                recoveredAttemptId);
    }

    RunnerLifecycle(
            Duration gracePeriod,
            Duration terminationWait,
            Consumer<Snapshot> journal,
            Executor drainExecutor,
            Clock clock) {
        this(gracePeriod, terminationWait, journal, drainExecutor, clock, null);
    }

    RunnerLifecycle(
            Duration gracePeriod,
            Duration terminationWait,
            Consumer<Snapshot> journal,
            Executor drainExecutor,
            Clock clock,
            String recoveredAttemptId) {
        this.gracePeriod = requireNonNegative(gracePeriod, "gracePeriod");
        this.terminationWait = requireNonNegative(terminationWait, "terminationWait");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.drainExecutor = Objects.requireNonNull(drainExecutor, "drainExecutor");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.lastWorkId = recoveredAttemptId;
        publish(snapshot());
    }

    public boolean tryClaim(String candidateWorkId) {
        return claim(candidateWorkId) == ClaimResult.ACCEPTED;
    }

    @FunctionalInterface
    public interface AttemptAdmission {
        boolean claim() throws Exception;
    }

    /** Reserves local capacity then obtains the canonical, cross-worker execution claim. */
    public ClaimResult claimForExecution(String attemptId, AttemptAdmission admission) throws Exception {
        Objects.requireNonNull(admission, "admission");
        ClaimResult local = claim(attemptId);
        if (local != ClaimResult.ACCEPTED) { return local; }
        try {
            if (admission.claim()) { return ClaimResult.ACCEPTED; }
            completeWork(attemptId, false);
            return ClaimResult.DUPLICATE;
        } catch (Exception failure) {
            completeWork(attemptId, false);
            throw failure;
        }
    }

    public ClaimResult claim(String candidateWorkId) {
        String requiredWorkId = requireWorkId(candidateWorkId);
        Snapshot changed;
        lock.lock();
        try {
            if (requiredWorkId.equals(workId) || requiredWorkId.equals(lastWorkId)) {
                return ClaimResult.DUPLICATE;
            }
            if (drainRequested || workId != null || state != State.ACCEPTING) {
                return ClaimResult.UNAVAILABLE;
            }
            workId = requiredWorkId;
            timedOutWorkId = null;
            state = State.CLAIMING;
            error = null;
            changed = snapshotLocked();
        } finally {
            lock.unlock();
        }
        try {
            publishRequired(changed);
        } catch (RuntimeException e) {
            lock.lock();
            try {
                if (requiredWorkId.equals(workId) && state == State.CLAIMING) {
                    workId = null;
                    state = State.ACCEPTING;
                    error = "Could not persist attempt claim";
                }
            } finally {
                lock.unlock();
            }
            throw e;
        }
        return ClaimResult.ACCEPTED;
    }

    public void markRunning(String expectedWorkId) {
        Snapshot changed;
        lock.lock();
        try {
            requireActiveWork(expectedWorkId);
            if (timedOutWorkId != null) {
                return;
            }
            state = drainRequested ? State.DRAINING : State.RUNNING;
            changed = snapshotLocked();
        } finally {
            lock.unlock();
        }
        publish(changed);
    }

    public void registerTermination(String expectedWorkId, Action termination) {
        Objects.requireNonNull(termination, "termination");
        boolean terminateImmediately;
        lock.lock();
        try {
            requireActiveWork(expectedWorkId);
            activeWorkTermination = termination;
            terminateImmediately = expectedWorkId.equals(timedOutWorkId);
        } finally {
            lock.unlock();
        }
        if (terminateImmediately) {
            runAction("late active-work termination", termination);
        }
    }

    public boolean wasTimedOut(String expectedWorkId) {
        lock.lock();
        try {
            return expectedWorkId != null && expectedWorkId.equals(timedOutWorkId);
        } finally {
            lock.unlock();
        }
    }

    public boolean timeoutWork(String expectedWorkId, String reason) {
        Action termination;
        Snapshot timedOut;
        lock.lock();
        try {
            if (workId == null || !workId.equals(expectedWorkId)) {
                return false;
            }
            if (expectedWorkId.equals(timedOutWorkId)) {
                return true;
            }
            timedOutWorkId = expectedWorkId;
            lastWorkState = State.TIMED_OUT;
            state = State.TIMED_OUT;
            error = reason == null || reason.isBlank()
                    ? "Execution deadline expired for work " + expectedWorkId
                    : reason;
            termination = activeWorkTermination;
            timedOut = snapshotLocked();
        } finally {
            lock.unlock();
        }
        publish(timedOut);
        String terminationFailure = runAction("terminate timed-out work", termination);
        if (terminationFailure != null) {
            lock.lock();
            try {
                error = combine(error, terminationFailure);
                timedOut = snapshotLocked();
            } finally {
                lock.unlock();
            }
            publish(timedOut);
        }
        return true;
    }

    public void completeWork(String expectedWorkId, boolean successful) {
        Snapshot terminal;
        Snapshot next;
        lock.lock();
        try {
            if (workId == null || !workId.equals(expectedWorkId)) {
                logger.warn("Ignoring completion for non-active work {}", expectedWorkId);
                return;
            }

            State outcome = expectedWorkId.equals(timedOutWorkId)
                    ? State.TIMED_OUT
                    : successful ? State.COMPLETED : State.FAILED;
            lastWorkState = outcome;
            lastWorkId = expectedWorkId;
            state = outcome;
            terminal = snapshotLocked();

            workId = null;
            activeWorkTermination = null;
            state = drainRequested ? State.DRAINING : State.ACCEPTING;
            next = snapshotLocked();
            workFinished.signalAll();
        } finally {
            lock.unlock();
        }
        publish(terminal);
        publish(next);
    }

    public boolean isDrainRequested() {
        lock.lock();
        try {
            return drainRequested;
        } finally {
            lock.unlock();
        }
    }

    public void quarantine(String reason) {
        lock.lock();
        try {
            drainRequested = true;
            state = State.FAILED;
            error = reason;
            drainReason = "operator review required";
            workFinished.signalAll();
            publishRequired(snapshotLocked());
        } finally {
            lock.unlock();
        }
    }

    public void awaitWorkCompletionOrDrain() throws InterruptedException {
        lock.lockInterruptibly();
        try {
            while (workId != null && !drainRequested) {
                workFinished.await();
            }
        } finally {
            lock.unlock();
        }
    }

    public Snapshot snapshot() {
        lock.lock();
        try {
            return snapshotLocked();
        } finally {
            lock.unlock();
        }
    }

    public void markConnected() {
        updateConnectionState(ConnectionState.CONNECTED);
    }

    /** Periodic responsiveness evidence, independent of broker availability or work duration. */
    public void refreshHealth() {
        lock.lock();
        try {
            publishRequired(snapshotLocked());
        } finally {
            lock.unlock();
        }
    }

    public void markDisconnected() {
        updateConnectionState(ConnectionState.DISCONNECTED);
    }

    private void updateConnectionState(ConnectionState next) {
        Snapshot changed;
        lock.lock();
        try {
            if (connectionState == next) {
                return;
            }
            connectionState = next;
            changed = snapshotLocked();
        } finally {
            lock.unlock();
        }
        publish(changed);
    }

    public CompletableFuture<Snapshot> requestDrain(
            String reason,
            Action stopAccepting,
            Action cleanup,
            Action terminateRunner) {
        Objects.requireNonNull(stopAccepting, "stopAccepting");
        Objects.requireNonNull(cleanup, "cleanup");
        Objects.requireNonNull(terminateRunner, "terminateRunner");

        Snapshot changed;
        CompletableFuture<Snapshot> result;
        lock.lock();
        try {
            if (drainFuture != null) {
                return drainFuture;
            }
            drainRequested = true;
            drainReason = reason == null || reason.isBlank() ? "unspecified" : reason;
            state = State.DRAINING;
            drainFuture = new CompletableFuture<>();
            result = drainFuture;
            changed = snapshotLocked();
            workFinished.signalAll();
        } finally {
            lock.unlock();
        }

        publish(changed);
        drainExecutor.execute(() -> performDrain(stopAccepting, cleanup, terminateRunner, result));
        return result;
    }

    private void performDrain(
            Action stopAccepting,
            Action cleanup,
            Action terminateRunner,
            CompletableFuture<Snapshot> result) {
        String failure = runAction("stop accepting work", stopAccepting);
        boolean cleanupConfirmed = failure == null;
        boolean completedInGrace = awaitNoActiveWork(gracePeriod);

        if (!completedInGrace) {
            Action termination = markTimedOut();
            String terminationFailure = runAction("terminate timed-out work", termination);
            failure = combine(failure, terminationFailure);
            cleanupConfirmed = cleanupConfirmed && terminationFailure == null;
            if (!awaitNoActiveWork(terminationWait)) {
                cleanupConfirmed = false;
                if (termination != null) {
                    failure = combine(failure, "Timed-out work did not exit within the termination wait");
                }
                abandonTimedOutWork();
            }
        }

        String cleanupFailure = runAction("runner resource cleanup", cleanup);
        failure = combine(failure, cleanupFailure);
        cleanupConfirmed = cleanupConfirmed && cleanupFailure == null;
        if (cleanupConfirmed) {
            failure = combine(failure, runAction("runner termination", terminateRunner));
        } else {
            failure = combine(failure,
                    "Runner retirement skipped because drain cleanup was not confirmed");
        }

        Snapshot terminal;
        lock.lock();
        try {
            error = combine(error, failure);
            state = failure == null ? State.TERMINATED : State.FAILED;
            terminal = snapshotLocked();
        } finally {
            lock.unlock();
        }
        publish(terminal);
        result.complete(terminal);
    }

    private boolean awaitNoActiveWork(Duration timeout) {
        long remainingNanos = timeout.toNanos();
        lock.lock();
        try {
            while (workId != null && remainingNanos > 0) {
                try {
                    remainingNanos = workFinished.awaitNanos(remainingNanos);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    error = combine(error, "Drain thread was interrupted");
                    return false;
                }
            }
            return workId == null;
        } finally {
            lock.unlock();
        }
    }

    private Action markTimedOut() {
        Snapshot timedOut;
        Action termination;
        lock.lock();
        try {
            if (workId != null && !workId.equals(timedOutWorkId)) {
                timedOutWorkId = workId;
                lastWorkState = State.TIMED_OUT;
                state = State.TIMED_OUT;
                error = "Shutdown grace period expired for work " + workId;
            }
            termination = activeWorkTermination;
            timedOut = snapshotLocked();
        } finally {
            lock.unlock();
        }
        publish(timedOut);
        return termination;
    }

    private void abandonTimedOutWork() {
        Snapshot draining;
        lock.lock();
        try {
            workId = null;
            activeWorkTermination = null;
            state = State.DRAINING;
            draining = snapshotLocked();
            workFinished.signalAll();
        } finally {
            lock.unlock();
        }
        publish(draining);
    }

    private String runAction(String description, Action action) {
        if (action == null) {
            return null;
        }
        try {
            action.run();
            return null;
        } catch (Exception e) {
            logger.error("Could not {}", description, e);
            String message = e.getMessage();
            return description + " failed" + (message == null || message.isBlank() ? "" : ": " + message);
        }
    }

    private void requireActiveWork(String expectedWorkId) {
        if (workId == null || !workId.equals(expectedWorkId)) {
            throw new IllegalStateException(
                    "Expected active work " + expectedWorkId + " but active work is " + workId);
        }
    }

    private Snapshot snapshotLocked() {
        return new Snapshot(
                state,
                lastWorkState,
                workId,
                lastWorkId,
                drainRequested,
                drainReason,
                error,
                connectionState,
                clock.instant());
    }

    private void publish(Snapshot snapshot) {
        try {
            journal.accept(snapshot);
        } catch (RuntimeException e) {
            logger.error("Could not persist runner lifecycle state {}", snapshot.state(), e);
        }
    }

    private void publishRequired(Snapshot snapshot) {
        journal.accept(snapshot);
    }

    private static String requireWorkId(String workId) {
        if (workId == null || workId.isBlank()) {
            throw new IllegalArgumentException("workId must not be blank");
        }
        return workId;
    }

    private static Duration requireNonNegative(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }

    private static String combine(String current, String addition) {
        if (addition == null || addition.isBlank()) {
            return current;
        }
        return current == null || current.isBlank() ? addition : current + "; " + addition;
    }
}
