package com.everyarrow.dittoe.swarm.runner.handler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunnerArtifactRetentionTest {
    @TempDir
    Path workingDirectory;

    @Test
    void protectsActiveAndRecoveryEvidenceWhileBoundingCompletedCsvFiles() throws Exception {
        Instant now = Instant.parse("2026-09-06T12:00:00Z");
        Path active = file("active.csv", now.minus(Duration.ofDays(30)));
        Path newest = file("newest.csv", now.minus(Duration.ofHours(1)));
        Path excess = file("excess.csv", now.minus(Duration.ofHours(2)));
        Path expired = file("expired.csv", now.minus(Duration.ofDays(8)));
        Path lifecycle = file("dittoe-runner-lifecycle-runner.json", now.minus(Duration.ofDays(30)));
        Path manualReview = file("dittoe-runner-completion-runner.json.manual-review", now.minus(Duration.ofDays(30)));

        new RunnerArtifactRetention(1, Duration.ofDays(7), Clock.fixed(now, ZoneOffset.UTC))
                .prune(workingDirectory, "active");

        assertTrue(Files.exists(active));
        assertTrue(Files.exists(newest));
        assertFalse(Files.exists(excess));
        assertFalse(Files.exists(expired));
        assertTrue(Files.exists(lifecycle));
        assertTrue(Files.exists(manualReview));
    }

    private Path file(String name, Instant modified) throws Exception {
        Path path = Files.writeString(workingDirectory.resolve(name), name);
        Files.setLastModifiedTime(path, FileTime.from(modified));
        return path;
    }
}
