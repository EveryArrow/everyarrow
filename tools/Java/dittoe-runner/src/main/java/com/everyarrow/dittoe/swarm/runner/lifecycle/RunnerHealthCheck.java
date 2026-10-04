package com.everyarrow.dittoe.swarm.runner.lifecycle;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** Read-only classification of the canonical lifecycle journal for deployment probes. */
public final class RunnerHealthCheck {
    public enum State {
        ALIVE,
        READY,
        BUSY,
        DRAINING,
        DISCONNECTED,
        UNAVAILABLE
    }

    public record Result(State state, boolean healthy, String detail) {
    }

    private RunnerHealthCheck() {
    }

    public static Result inspect(Path journalPath) {
        return inspect(journalPath, Clock.systemUTC());
    }

    static Result inspect(Path journalPath, Clock clock) {
        if (!Files.isRegularFile(journalPath)) {
            return new Result(State.UNAVAILABLE, false, "lifecycle journal is missing");
        }
        try {
            JsonObject json = JsonParser.parseString(Files.readString(journalPath)).getAsJsonObject();
            Instant updated = Instant.parse(json.get("updatedAt").getAsString());
            Duration age = Duration.between(updated, clock.instant());
            long pid = json.get("processId").getAsLong();
            Instant started = Instant.parse(json.get("processStartedAt").getAsString());
            boolean sameLiveProcess = ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
                    .flatMap(handle -> handle.info().startInstant()).filter(started::equals).isPresent();
            if (!sameLiveProcess || age.isNegative() || age.compareTo(Duration.ofSeconds(45)) > 0) {
                return new Result(State.UNAVAILABLE, false, "lifecycle evidence is stale or belongs to another process");
            }
            String lifecycleState = json.get("state").getAsString();
            String connectionState = json.has("connectionState")
                    ? json.get("connectionState").getAsString()
                    : "STARTING";
            boolean drainRequested = json.has("drainRequested") && json.get("drainRequested").getAsBoolean();
            if ("FAILED".equals(lifecycleState) && drainRequested) {
                return new Result(State.ALIVE, true, "quarantined; operator review required");
            }
            if ("DRAINING".equals(lifecycleState) || drainRequested) {
                return new Result(State.DRAINING, true, lifecycleState);
            }
            if ("DISCONNECTED".equals(connectionState)) {
                return new Result(State.DISCONNECTED, true, lifecycleState);
            }
            if ("CLAIMING".equals(lifecycleState) || "RUNNING".equals(lifecycleState)
                    || "TIMED_OUT".equals(lifecycleState)) {
                return new Result(State.BUSY, true, lifecycleState);
            }
            if ("ACCEPTING".equals(lifecycleState) && "CONNECTED".equals(connectionState)) {
                return new Result(State.READY, true, lifecycleState);
            }
            return new Result(State.ALIVE, true, lifecycleState);
        } catch (Exception e) {
            return new Result(State.UNAVAILABLE, false, "lifecycle journal is unreadable");
        }
    }
}
