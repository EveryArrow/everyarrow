package com.everyarrow.dittoe.swarm.runner.handler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/** Bounds runner-owned error CSV artifacts without touching recovery or execution logs. */
final class RunnerArtifactRetention {
    private final int maximumCompletedArtifacts;
    private final Duration maximumAge;
    private final Clock clock;

    RunnerArtifactRetention(int maximumCompletedArtifacts, Duration maximumAge) {
        this(maximumCompletedArtifacts, maximumAge, Clock.systemUTC());
    }

    RunnerArtifactRetention(int maximumCompletedArtifacts, Duration maximumAge, Clock clock) {
        if (maximumCompletedArtifacts < 1 || maximumAge.isNegative() || maximumAge.isZero()) {
            throw new IllegalArgumentException("Artifact retention bounds must be positive");
        }
        this.maximumCompletedArtifacts = maximumCompletedArtifacts;
        this.maximumAge = maximumAge;
        this.clock = clock;
    }

    void prune(Path workingDirectory, String activeMetadataId) throws IOException {
        if (!Files.isDirectory(workingDirectory)) {
            return;
        }
        String activeFileName = activeMetadataId + ".csv";
        Instant oldestAllowed = clock.instant().minus(maximumAge);
        List<Path> completed;
        try (var paths = Files.list(workingDirectory)) {
            completed = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().matches("[A-Za-z0-9._-]+\\.csv"))
                    .filter(path -> !path.getFileName().toString().equals(activeFileName))
                    .sorted(Comparator.comparing(this::lastModified).reversed())
                    .toList();
        }
        for (int index = 0; index < completed.size(); index++) {
            Path candidate = completed.get(index);
            if (index >= maximumCompletedArtifacts || lastModified(candidate).isBefore(oldestAllowed)) {
                Files.deleteIfExists(candidate);
            }
        }
    }

    private Instant lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant();
        } catch (IOException e) {
            throw new IllegalStateException("Could not read runner artifact timestamp: " + path, e);
        }
    }
}
