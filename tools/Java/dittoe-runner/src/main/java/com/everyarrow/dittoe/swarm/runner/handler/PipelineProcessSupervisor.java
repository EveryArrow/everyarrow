package com.everyarrow.dittoe.swarm.runner.handler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Applies bounded execution and cleanup policy to one process started by the runner. */
final class PipelineProcessSupervisor {
    private static final Logger logger = LoggerFactory.getLogger(PipelineProcessSupervisor.class);

    private final Duration executionDeadline;
    private final Duration gracefulTerminationWait;
    private final Duration forcedTerminationWait;
    private final Duration streamJoinWait;
    private final AtomicBoolean terminationStarted = new AtomicBoolean();
    private volatile boolean cleanupConfirmed;

    PipelineProcessSupervisor(
            Duration executionDeadline,
            Duration gracefulTerminationWait,
            Duration forcedTerminationWait,
            Duration streamJoinWait) {
        this.executionDeadline = requirePositive(executionDeadline, "executionDeadline");
        this.gracefulTerminationWait = requirePositive(gracefulTerminationWait, "gracefulTerminationWait");
        this.forcedTerminationWait = requirePositive(forcedTerminationWait, "forcedTerminationWait");
        this.streamJoinWait = requirePositive(streamJoinWait, "streamJoinWait");
    }

    boolean awaitExecution(Process process) throws InterruptedException {
        return process.waitFor(executionDeadline.toMillis(), TimeUnit.MILLISECONDS);
    }

    void terminateOwnedTree(String pipelineMetadataId, Process process) throws InterruptedException {
        if (!terminationStarted.compareAndSet(false, true)) {
            awaitTerminationAttempt();
            return;
        }

        List<ProcessHandle> owned = snapshotOwnedTree(process);
        logger.warn("Terminating owned process tree for pipeline {} after timeout", pipelineMetadataId);
        signal(owned, false);
        if (!awaitStopped(owned, gracefulTerminationWait)) {
            logger.error("Owned process tree for pipeline {} ignored graceful termination; forcing exit",
                    pipelineMetadataId);
            signal(owned, true);
            cleanupConfirmed = awaitStopped(owned, forcedTerminationWait);
        } else {
            cleanupConfirmed = true;
        }
        if (!cleanupConfirmed) {
            throw new IllegalStateException("Owned pipeline process tree did not terminate within configured waits");
        }
    }

    boolean joinReaders(Process process, Thread... readers) throws InterruptedException {
        long deadline = System.nanoTime() + streamJoinWait.toNanos();
        for (Thread reader : readers) {
            joinUntil(reader, deadline);
        }
        if (allStopped(readers)) {
            return true;
        }

        closeProcessStreams(process);
        for (Thread reader : readers) {
            if (reader.isAlive()) {
                reader.interrupt();
            }
        }
        long closeDeadline = System.nanoTime() + streamJoinWait.toNanos();
        for (Thread reader : readers) {
            joinUntil(reader, closeDeadline);
        }
        return allStopped(readers);
    }

    boolean cleanupConfirmed() {
        return cleanupConfirmed;
    }

    void confirmNormalExit() {
        cleanupConfirmed = true;
    }

    private void awaitTerminationAttempt() throws InterruptedException {
        long deadline = System.nanoTime() + gracefulTerminationWait.plus(forcedTerminationWait).toNanos();
        while (!cleanupConfirmed && System.nanoTime() < deadline) {
            TimeUnit.MILLISECONDS.sleep(10);
        }
        if (!cleanupConfirmed) {
            throw new IllegalStateException("Concurrent owned-process termination did not confirm cleanup");
        }
    }

    private static List<ProcessHandle> snapshotOwnedTree(Process process) {
        List<ProcessHandle> handles = new ArrayList<>(process.descendants().toList());
        handles.sort(Comparator.comparingLong(ProcessHandle::pid).reversed());
        handles.add(process.toHandle());
        return handles;
    }

    private static void signal(List<ProcessHandle> handles, boolean forcibly) {
        for (ProcessHandle handle : handles) {
            if (!handle.isAlive()) {
                continue;
            }
            if (forcibly) {
                handle.destroyForcibly();
            } else {
                handle.destroy();
            }
        }
    }

    private static boolean awaitStopped(List<ProcessHandle> handles, Duration wait) throws InterruptedException {
        long deadline = System.nanoTime() + wait.toNanos();
        while (handles.stream().anyMatch(ProcessHandle::isAlive)) {
            if (System.nanoTime() >= deadline) {
                return false;
            }
            TimeUnit.MILLISECONDS.sleep(10);
        }
        return true;
    }

    private static void joinUntil(Thread thread, long deadline) throws InterruptedException {
        while (thread.isAlive()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return;
            }
            TimeUnit.NANOSECONDS.timedJoin(thread, remaining);
        }
    }

    private static boolean allStopped(Thread[] readers) {
        for (Thread reader : readers) {
            if (reader.isAlive()) {
                return false;
            }
        }
        return true;
    }

    private static void closeProcessStreams(Process process) {
        try {
            process.getInputStream().close();
        } catch (IOException ignored) {
        }
        try {
            process.getErrorStream().close();
        } catch (IOException ignored) {
        }
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
        }
    }

    private static Duration requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }
}
