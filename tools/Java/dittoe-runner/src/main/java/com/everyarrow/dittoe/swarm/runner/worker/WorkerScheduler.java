package com.everyarrow.dittoe.swarm.runner.worker;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class WorkerScheduler {
    private static final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(10);

    private WorkerScheduler() {
    }

    public static ScheduledExecutorService get() {
        return scheduler;
    }

    public static void shutdown(Duration timeout) {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                scheduler.shutdownNow();
                if (!scheduler.awaitTermination(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException("DITTOE Runner worker scheduler did not terminate");
                }
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping DITTOE Runner worker scheduler", e);
        }
    }
}
