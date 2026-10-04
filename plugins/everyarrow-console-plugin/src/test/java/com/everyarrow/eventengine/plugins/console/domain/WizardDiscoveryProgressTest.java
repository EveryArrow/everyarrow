package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.ResourceDiscoveryProgress;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WizardDiscoveryProgressTest {
    @Test
    void publishesTheLatestMessageWhileProviderCallIsStillBlocked() throws Exception {
        var received = new CompletableFuture<ResourceDiscoveryProgress>();
        var expected = new ResourceDiscoveryProgress("Reading table metadata: sales.Orders", 12);
        try (var reporter = new WizardDiscoveryOperation.ProgressReporter(progress -> {
            if (progress.equals(expected)) received.complete(progress);
        })) {
            reporter.accept(new ResourceDiscoveryProgress("Discovering BigQuery datasets", 0));
            reporter.accept(expected);
            // No subsequent callback or close: the slow provider call must not hide the latest update.
            assertEquals(expected, received.get(3, TimeUnit.SECONDS));
        }
    }

    @Test
    void closeFlushesTheFinalCountBeforeCompletionAndSurfacesStorageFailure() {
        var stored = new AtomicReference<ResourceDiscoveryProgress>();
        var expected = new ResourceDiscoveryProgress("BigQuery catalog loaded", 42);
        try (var reporter = new WizardDiscoveryOperation.ProgressReporter(stored::set)) {
            reporter.accept(expected);
        }
        assertEquals(expected, stored.get());
        assertThrows(IllegalStateException.class, () -> {
            try (var reporter = new WizardDiscoveryOperation.ProgressReporter(progress -> {
                throw new IllegalStateException("Fixture storage unavailable");
            })) {
                reporter.accept(expected);
            }
        });
    }
}
