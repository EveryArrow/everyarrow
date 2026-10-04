package com.everyarrow.dittoe.swarm.runner.lifecycle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunnerHealthCheckTest {
    @TempDir
    Path tempDir;

    @Test
    void classifiesLifecycleAndConnectionStatesWithoutChangingEvidence() throws Exception {
        assertState("ACCEPTING", "STARTING", false, RunnerHealthCheck.State.ALIVE);
        assertState("ACCEPTING", "CONNECTED", false, RunnerHealthCheck.State.READY);
        assertState("RUNNING", "CONNECTED", false, RunnerHealthCheck.State.BUSY);
        assertState("RUNNING", "DISCONNECTED", false, RunnerHealthCheck.State.DISCONNECTED);
        assertState("DRAINING", "CONNECTED", true, RunnerHealthCheck.State.DRAINING);
    }

    @Test
    void disconnectedAndBusyRemainLiveToAvoidProbeRestartLoops() throws Exception {
        assertTrue(result("RUNNING", "CONNECTED", false).healthy());
        assertTrue(result("RUNNING", "DISCONNECTED", false).healthy());
    }

    @Test
    void missingOrMalformedEvidenceIsUnavailable() throws Exception {
        assertFalse(RunnerHealthCheck.inspect(tempDir.resolve("missing.json")).healthy());
        Path malformed = Files.writeString(tempDir.resolve("malformed.json"), "not-json");
        assertEquals(RunnerHealthCheck.State.UNAVAILABLE, RunnerHealthCheck.inspect(malformed).state());
    }

    @Test
    void staleEvidenceAndWrongProcessGenerationCannotReportReady() throws Exception {
        result("ACCEPTING", "CONNECTED", false);
        Path journal = tempDir.resolve("health.json");
        assertFalse(RunnerHealthCheck.inspect(journal,
                Clock.fixed(Instant.now().plusSeconds(60), ZoneOffset.UTC)).healthy());
        String text = Files.readString(journal).replace(
                ProcessHandle.current().info().startInstant().orElseThrow().toString(), "2000-01-01T00:00:00Z");
        Files.writeString(journal, text);
        assertFalse(RunnerHealthCheck.inspect(journal).healthy());
    }

    private void assertState(String lifecycle, String connection, boolean draining, RunnerHealthCheck.State expected)
            throws Exception {
        assertEquals(expected, result(lifecycle, connection, draining).state());
    }

    private RunnerHealthCheck.Result result(String lifecycle, String connection, boolean draining) throws Exception {
        Path journal = tempDir.resolve("health.json");
        Files.writeString(journal, """
                {"state":"%s","connectionState":"%s","drainRequested":%s,
                 "updatedAt":"%s","processId":%d,"processStartedAt":"%s"}
                """.formatted(lifecycle, connection, draining, Instant.now(), ProcessHandle.current().pid(),
                        ProcessHandle.current().info().startInstant().orElseThrow()));
        return RunnerHealthCheck.inspect(journal);
    }
}
