package com.everyarrow.dittoe.swarm.runner.activemq.queue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CompletionOutboxTest {
    @TempDir
    Path tempDir;

    @Test
    void completionSurvivesReportingFailureUntilConfirmed() throws Exception {
        CompletionOutbox outbox = new CompletionOutbox(tempDir.resolve("completion.json"));
        outbox.save("{\"pipelineExecutionId\":\"attempt-1\"}");

        CompletionOutbox afterRestart = new CompletionOutbox(tempDir.resolve("completion.json"));
        assertEquals("{\"pipelineExecutionId\":\"attempt-1\"}",
                afterRestart.load().orElseThrow());

        afterRestart.clear();
        assertTrue(afterRestart.load().isEmpty());
    }

    @Test
    void pendingCompletionCannotBeOverwritten() throws Exception {
        CompletionOutbox outbox = new CompletionOutbox(tempDir.resolve("completion.json"));
        outbox.save("result-one");

        assertThrows(java.io.IOException.class, () -> outbox.save("result-two"));
        assertEquals("result-one", outbox.load().orElseThrow());
    }

    @Test
    void exhaustedRetriesRetainResultForManualReview() throws Exception {
        Path path = tempDir.resolve("completion.json");
        CompletionOutbox outbox = new CompletionOutbox(path);
        outbox.save("result-one");

        assertTrue(outbox.recordFailure(2));
        assertFalse(outbox.recordFailure(2));
        assertTrue(outbox.load().isEmpty());
        assertEquals("result-one", Files.readString(
                path.resolveSibling(path.getFileName() + ".manual-review")));
    }
}
