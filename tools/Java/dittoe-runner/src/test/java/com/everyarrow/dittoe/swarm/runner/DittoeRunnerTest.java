package com.everyarrow.dittoe.swarm.runner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DittoeRunnerTest {
    @TempDir
    Path tempDirectory;

    @Test
    void requiresProviderBootstrapToCreateTheWorkingDirectory() {
        assertEquals(
                tempDirectory.toAbsolutePath().normalize(),
                DittoeRunner.requireWritableWorkingDirectory(tempDirectory));
        assertThrows(
                IllegalStateException.class,
                () -> DittoeRunner.requireWritableWorkingDirectory(tempDirectory.resolve("missing")));
    }

    @Test
    void runtimeValidationRequiresTheSingleExplicitArgument() {
        assertTrue(DittoeRunner.isRuntimeValidationRequested(new String[]{"--validate-runtime"}));
        assertFalse(DittoeRunner.isRuntimeValidationRequested(new String[0]));
        assertFalse(DittoeRunner.isRuntimeValidationRequested(new String[]{"--validate-runtime", "unexpected"}));
        assertFalse(DittoeRunner.isRuntimeValidationRequested(null));
    }

    @Test
    void lifecycleJournalIsIsolatedBySanitizedContainerIdentity() {
        assertEquals(
                tempDirectory.resolve("dittoe-runner-lifecycle-runner_1.json"),
                DittoeRunner.resolveLifecycleJournalPath(tempDirectory, "runner/1", "shared-runner"));
        assertEquals(
                tempDirectory.resolve("dittoe-runner-lifecycle-local-runner-2.json"),
                DittoeRunner.resolveLifecycleJournalPath(tempDirectory, null, "local-runner-2"));
    }
}
