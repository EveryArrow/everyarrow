package com.everyarrow.dittoe.swarm.runner.handler;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunPipelineHandlerTest {
    @TempDir
    Path tempDir;

    @Test
    void loadExecutionSummaryRetainsFullEfsPayload() throws Exception {
        Path summaryDirectory = tempDir.resolve("pipeline").resolve("1234");
        Files.createDirectories(summaryDirectory);
        Files.writeString(summaryDirectory.resolve("summary.json"), """
                {
                  "rowsRead": 125,
                  "rowsWritten": 120,
                  "errorRowCount": 5,
                  "isJobBatched": false,
                  "dateStarted": "2026-07-14T09:00:00Z",
                  "stages": [{"name": "write", "rowsWritten": 120}]
                }
                """);

        RunPipelineHandler.ExecutionSummary summary =
                RunPipelineHandler.loadExecutionSummary(tempDir.toString(), "pipeline", "1234");

        assertNotNull(summary);
        assertEquals(125, summary.rowsRead());
        assertEquals(120, summary.rowsWritten());
        assertEquals(5, summary.errorRows());
        assertEquals("2026-07-14T09:00:00Z", summary.statistics().get("dateStarted").getAsString());
        assertEquals(120, summary.statistics().getAsJsonArray("stages")
                .get(0).getAsJsonObject().get("rowsWritten").getAsLong());
    }

    @Test
    void childExecutionUsesTheAbsoluteSingleDittoeRunnerJar() throws Exception {
        Path runnerJar = tempDir.resolve("dittoe-runner.jar");
        Files.writeString(runnerJar, "test artifact");

        List<String> command = RunPipelineHandler.getRunCommand("metadata-id", "pipeline-name", runnerJar);

        int classpathIndex = command.indexOf("-cp");
        assertTrue(classpathIndex >= 0);
        assertEquals(runnerJar.toAbsolutePath().normalize().toString(), command.get(classpathIndex + 1));
        assertEquals("com.everyarrow.dittoe.pipelines.execution.Driver", command.get(classpathIndex + 2));
        assertFalse(command.contains("-jar"));
        assertFalse(command.contains("runner.jar"));
        assertFalse(command.contains("tap-runner.jar"));
    }

    @Test
    void runtimeFilesystemKeyRejectsDisplayNamePathSegments() {
        assertEquals("metadata-id", RunPipelineHandler.safeRuntimeKey("metadata-id"));
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> RunPipelineHandler.safeRuntimeKey("pipeline/s3/object.csv"));
    }

    @Test
    void childHeapRemainsInsideTheSharedContainerBudget() {
        assertEquals(384, RunPipelineHandler.boundedChildHeapMb(768, null, 50L));
        assertEquals(537, RunPipelineHandler.boundedChildHeapMb(768, 700L, null));
        assertEquals(128, RunPipelineHandler.boundedChildHeapMb(768, 64L, null));
    }

    @Test
    void executionMessageRequiresProjectIdentityBeforeClaimingWork() {
        JsonObject message = new JsonObject();
        message.addProperty("instanceId", "runner-1");
        message.addProperty("pipelineMetadataId", "metadata-1");
        message.addProperty("pipelineMetadataGroupId", "group-1");

        assertFalse(RunPipelineHandler.handle(message));
    }
}
