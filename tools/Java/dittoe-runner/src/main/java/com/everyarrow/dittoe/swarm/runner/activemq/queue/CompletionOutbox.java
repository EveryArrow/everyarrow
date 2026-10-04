package com.everyarrow.dittoe.swarm.runner.activemq.queue;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.StandardOpenOption;
import jakarta.jms.JMSException;

/**
 * Single-runner durable outbox for the one terminal result that may be pending.
 * The controller status row remains authoritative; this file only preserves
 * delivery until Artemis accepts the attempt-fenced callback.
 */
final class CompletionOutbox {
    private final Path path;
    private final Path attemptsPath;
    private final Path manualReviewPath;

    CompletionOutbox(Path path) {
        this.path = Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
        this.attemptsPath = this.path.resolveSibling(this.path.getFileName() + ".attempts");
        this.manualReviewPath = this.path.resolveSibling(this.path.getFileName() + ".manual-review");
    }

    synchronized void save(String message) throws IOException {
        Files.createDirectories(path.getParent());
        try (FileChannel channel = lockChannel(); FileLock lock = acquireLock(channel)) {
            saveLocked(message);
        }
    }

    private void saveLocked(String message) throws IOException {
        if (Files.isRegularFile(path)) {
            String existing = Files.readString(path);
            if (existing.equals(message)) {
                return;
            }
            throw new IOException("A different terminal result is still awaiting delivery");
        }
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(temporary, message);
        try {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.writeString(attemptsPath, "0");
    }

    synchronized Optional<String> load() throws IOException {
        return Files.isRegularFile(path) ? Optional.of(Files.readString(path)) : Optional.empty();
    }

    synchronized void clear() throws IOException {
        Files.deleteIfExists(path);
        Files.deleteIfExists(attemptsPath);
    }

    synchronized boolean recordFailure(int maximumAttempts) throws IOException {
        int attempts = Files.isRegularFile(attemptsPath)
                ? Integer.parseInt(Files.readString(attemptsPath).trim()) : 0;
        attempts++;
        if (attempts >= maximumAttempts) {
            Path archive = Files.exists(manualReviewPath)
                    ? manualReviewPath.resolveSibling(manualReviewPath.getFileName() + "." + UUID.randomUUID())
                    : manualReviewPath;
            Files.move(path, archive);
            Files.deleteIfExists(attemptsPath);
            return false;
        }
        Files.writeString(attemptsPath, Integer.toString(attempts));
        return true;
    }

    @FunctionalInterface
    interface Publisher { void send(String message) throws JMSException; }

    /** Holds cross-process ownership through load, broker publication and deletion. */
    synchronized Optional<String> deliver(Publisher publisher, int maximumAttempts) throws IOException, JMSException {
        if (maximumAttempts < 1) { throw new IllegalArgumentException("Completion retry bound must be positive"); }
        Files.createDirectories(path.getParent());
        try (FileChannel channel = lockChannel(); FileLock lock = acquireLock(channel)) {
            Optional<String> pending = load();
            if (pending.isEmpty()) { return Optional.empty(); }
            try {
                publisher.send(pending.get());
            } catch (JMSException failure) {
                recordFailure(maximumAttempts);
                throw failure;
            }
            clear();
            return pending;
        }
    }

    private FileChannel lockChannel() throws IOException {
        return FileChannel.open(path.resolveSibling(path.getFileName() + ".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    }

    private static FileLock acquireLock(FileChannel channel) throws IOException {
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) { throw new IOException("Completion is being handled by another worker"); }
            return lock;
        } catch (OverlappingFileLockException busy) {
            throw new IOException("Completion is being handled by another worker", busy);
        }
    }
}
