package com.everyarrow.dittoe.swarm.runner.lifecycle;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Persists the latest runner lifecycle snapshot as a replace-safe JSON file.
 */
public final class RunnerLifecycleFileJournal implements Consumer<RunnerLifecycle.Snapshot> {
    private static final Logger logger = LoggerFactory.getLogger(RunnerLifecycleFileJournal.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path journalPath;

    public RunnerLifecycleFileJournal(Path journalPath) {
        this.journalPath = Objects.requireNonNull(journalPath, "journalPath").toAbsolutePath().normalize();
    }

    @Override
    public synchronized void accept(RunnerLifecycle.Snapshot snapshot) {
        JsonObject json = new JsonObject();
        json.addProperty("state", snapshot.state().name());
        if (snapshot.lastWorkState() != null) {
            json.addProperty("lastWorkState", snapshot.lastWorkState().name());
        }
        if (snapshot.workId() != null) {
            json.addProperty("workId", snapshot.workId());
        }
        if (snapshot.lastWorkId() != null) {
            json.addProperty("lastWorkId", snapshot.lastWorkId());
        }
        json.addProperty("drainRequested", snapshot.drainRequested());
        if (snapshot.drainReason() != null) {
            json.addProperty("drainReason", snapshot.drainReason());
        }
        if (snapshot.error() != null) {
            json.addProperty("error", snapshot.error());
        }
        json.addProperty("connectionState", snapshot.connectionState().name());
        json.addProperty("updatedAt", snapshot.updatedAt().toString());
        json.addProperty("processId", ProcessHandle.current().pid());
        json.addProperty("processStartedAt", ProcessHandle.current().info().startInstant()
                .orElseThrow(() -> new IllegalStateException("Runner process identity is unavailable")).toString());

        Path parent = journalPath.getParent();
        Path temporary = journalPath.resolveSibling(journalPath.getFileName() + ".tmp");
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(temporary, GSON.toJson(json));
            moveIntoPlace(temporary);
        } catch (IOException e) {
            logger.error("Could not write runner lifecycle journal {}", journalPath, e);
            throw new IllegalStateException("Could not persist runner lifecycle journal", e);
        }
    }

    public synchronized String readBlockedAttemptId() {
        if (Files.notExists(journalPath)) {
            return null;
        }
        try {
            JsonObject json = JsonParser.parseString(Files.readString(journalPath)).getAsJsonObject();
            RunnerLifecycle.State state = RunnerLifecycle.State.valueOf(json.get("state").getAsString());
            java.time.Instant.parse(json.get("updatedAt").getAsString());
            if ((state == RunnerLifecycle.State.CLAIMING || state == RunnerLifecycle.State.RUNNING)
                    && (!json.has("workId") || json.get("workId").isJsonNull())) {
                throw new IllegalStateException("Active recovery journal has no attempt identity");
            }
            if (json.has("workId") && !json.get("workId").isJsonNull()) {
                return json.get("workId").getAsString();
            }
            if (json.has("lastWorkId") && !json.get("lastWorkId").isJsonNull()) {
                return json.get("lastWorkId").getAsString();
            }
        } catch (Exception e) {
            logger.error("Could not read runner lifecycle journal {}", journalPath, e);
            throw new IllegalStateException("Recovery journal is unreadable; runner requires review", e);
        }
        return null;
    }

    private void moveIntoPlace(Path temporary) throws IOException {
        try {
            Files.move(
                    temporary,
                    journalPath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, journalPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
