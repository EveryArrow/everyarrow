package com.everyarrow.dittoe.swarm.runner.activemq.queue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the existing file adapter across separate owner instances, without a broker. */
class CompletionOutboxIntegrationTest {
    @TempDir Path directory;

    @Test
    void restartPreservesPendingResultAndRetryBudget() throws Exception {
        Path path = directory.resolve("outbox.json");
        CompletionOutbox first = new CompletionOutbox(path);
        first.save("attempt-a");
        assertTrue(first.recordFailure(2));
        CompletionOutbox restarted = new CompletionOutbox(path);
        assertEquals("attempt-a", restarted.load().orElseThrow());
        assertFalse(restarted.recordFailure(2));
        assertEquals("attempt-a", Files.readString(directory.resolve("outbox.json.manual-review")));
    }

    @Test
    void concurrentPublisherCannotClearAnotherPublishersPendingResult() throws Exception {
        Path path = directory.resolve("shared.json");
        CompletionOutbox first = new CompletionOutbox(path);
        CompletionOutbox second = new CompletionOutbox(path);
        first.save("attempt-a");
        first.deliver(message -> {
            assertEquals("attempt-a", message);
            assertThrows(java.io.IOException.class, () -> second.deliver(ignored -> fail("duplicate publish"), 2));
        }, 2);
        assertTrue(second.load().isEmpty());
    }

    @Test
    void laterExhaustedResultMustNotOverwriteEarlierManualReviewEvidence() throws Exception {
        Path path = directory.resolve("outbox.json");
        CompletionOutbox first = new CompletionOutbox(path);
        first.save("attempt-a");
        first.recordFailure(1);
        CompletionOutbox later = new CompletionOutbox(path);
        later.save("attempt-b");
        later.recordFailure(1);
        assertEquals("attempt-a", Files.readString(directory.resolve("outbox.json.manual-review")),
                "Older unknown-effects evidence must survive later failures (#99)");
    }
}
