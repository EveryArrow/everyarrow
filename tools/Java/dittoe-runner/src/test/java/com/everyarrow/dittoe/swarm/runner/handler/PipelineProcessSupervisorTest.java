package com.everyarrow.dittoe.swarm.runner.handler;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PipelineProcessSupervisorTest {
    @Test
    void normalCompletionDoesNotTerminateProcess() throws Exception {
        FakeProcess process = new FakeProcess(false, false);
        PipelineProcessSupervisor supervisor = supervisor();

        assertTrue(supervisor.awaitExecution(process));
        supervisor.confirmNormalExit();

        assertTrue(supervisor.cleanupConfirmed());
        assertFalse(process.handle.destroyCalled.get());
    }

    @Test
    void deadlineTerminatesOwnedProcessAndDescendant() throws Exception {
        FakeProcess process = new FakeProcess(true, false);
        FakeProcessHandle child = new FakeProcessHandle(2, true, false);
        process.handle.child = child;
        PipelineProcessSupervisor supervisor = supervisor();

        assertFalse(supervisor.awaitExecution(process));
        supervisor.terminateOwnedTree("pipeline-1", process);

        assertTrue(process.handle.destroyCalled.get());
        assertTrue(child.destroyCalled.get());
        assertTrue(supervisor.cleanupConfirmed());
    }

    @Test
    void childIgnoringGracefulTerminationIsForcedAndWaitedFor() throws Exception {
        FakeProcess process = new FakeProcess(true, true);
        FakeProcessHandle child = new FakeProcessHandle(2, true, true);
        process.handle.child = child;
        PipelineProcessSupervisor supervisor = supervisor();

        supervisor.terminateOwnedTree("pipeline-2", process);

        assertTrue(process.handle.forceCalled.get());
        assertTrue(child.forceCalled.get());
        assertTrue(supervisor.cleanupConfirmed());
    }

    @Test
    void concurrentCancellationRunsOneOwnedTreeTermination() throws Exception {
        FakeProcess process = new FakeProcess(true, true);
        PipelineProcessSupervisor supervisor = supervisor();

        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> terminate(supervisor, process));
        CompletableFuture<Void> second = CompletableFuture.runAsync(() -> terminate(supervisor, process));
        CompletableFuture.allOf(first, second).get(1, TimeUnit.SECONDS);

        assertTrue(supervisor.cleanupConfirmed());
        assertTrue(process.handle.forceCount.get() == 1);
    }

    @Test
    void readerJoinIsBoundedWhenReaderIgnoresInterruption() throws Exception {
        FakeProcess process = new FakeProcess(false, false);
        AtomicBoolean stop = new AtomicBoolean();
        Thread reader = new Thread(() -> {
            while (!stop.get()) {
                Thread.onSpinWait();
            }
        });
        reader.start();

        long started = System.nanoTime();
        assertFalse(supervisor().joinReaders(process, reader));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        stop.set(true);
        reader.join(500);

        assertTrue(elapsedMillis < 500);
    }

    private static void terminate(PipelineProcessSupervisor supervisor, Process process) {
        try {
            supervisor.terminateOwnedTree("pipeline-race", process);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static PipelineProcessSupervisor supervisor() {
        return new PipelineProcessSupervisor(
                Duration.ofMillis(1),
                Duration.ofMillis(20),
                Duration.ofMillis(20),
                Duration.ofMillis(20));
    }

    private static final class FakeProcess extends Process {
        private final FakeProcessHandle handle;

        private FakeProcess(boolean alive, boolean ignoresGracefulTermination) {
            handle = new FakeProcessHandle(1, alive, ignoresGracefulTermination);
        }

        @Override public OutputStream getOutputStream() { return new ByteArrayOutputStream(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public InputStream getErrorStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public int waitFor() { handle.alive.set(false); return 0; }
        @Override public boolean waitFor(long timeout, TimeUnit unit) { return !handle.alive.get(); }
        @Override public int exitValue() { if (handle.alive.get()) throw new IllegalThreadStateException(); return 0; }
        @Override public void destroy() { handle.destroy(); }
        @Override public Process destroyForcibly() { handle.destroyForcibly(); return this; }
        @Override public boolean isAlive() { return handle.isAlive(); }
        @Override public ProcessHandle toHandle() { return handle; }
        @Override public Stream<ProcessHandle> descendants() {
            return handle.child == null ? Stream.empty() : Stream.of(handle.child);
        }
    }

    private static final class FakeProcessHandle implements ProcessHandle {
        private final long pid;
        private final boolean ignoresGracefulTermination;
        private final AtomicBoolean alive;
        private final AtomicBoolean destroyCalled = new AtomicBoolean();
        private final AtomicBoolean forceCalled = new AtomicBoolean();
        private final AtomicInteger forceCount = new AtomicInteger();
        private FakeProcessHandle child;

        private FakeProcessHandle(long pid, boolean alive, boolean ignoresGracefulTermination) {
            this.pid = pid;
            this.alive = new AtomicBoolean(alive);
            this.ignoresGracefulTermination = ignoresGracefulTermination;
        }

        @Override public long pid() { return pid; }
        @Override public Optional<ProcessHandle> parent() { return Optional.empty(); }
        @Override public Stream<ProcessHandle> children() { return child == null ? Stream.empty() : Stream.of(child); }
        @Override public Stream<ProcessHandle> descendants() { return children(); }
        @Override public Info info() { return new FakeInfo(); }
        @Override public CompletableFuture<ProcessHandle> onExit() {
            return alive.get() ? new CompletableFuture<>() : CompletableFuture.completedFuture(this);
        }
        @Override public boolean supportsNormalTermination() { return true; }
        @Override public boolean destroy() {
            destroyCalled.set(true);
            if (!ignoresGracefulTermination) alive.set(false);
            return true;
        }
        @Override public boolean destroyForcibly() {
            forceCalled.set(true);
            forceCount.incrementAndGet();
            alive.set(false);
            return true;
        }
        @Override public boolean isAlive() { return alive.get(); }
        @Override public int compareTo(ProcessHandle other) { return Long.compare(pid, other.pid()); }
    }

    private static final class FakeInfo implements ProcessHandle.Info {
        @Override public Optional<String> command() { return Optional.empty(); }
        @Override public Optional<String> commandLine() { return Optional.empty(); }
        @Override public Optional<String[]> arguments() { return Optional.empty(); }
        @Override public Optional<Instant> startInstant() { return Optional.empty(); }
        @Override public Optional<Duration> totalCpuDuration() { return Optional.empty(); }
        @Override public Optional<String> user() { return Optional.empty(); }
    }
}
