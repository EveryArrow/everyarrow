package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.ResourceDiscoveryProgress;
import com.google.gson.JsonObject;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.slf4j.LoggerFactory;

/** Catalog results and live progress use the existing customer-scoped operation receipt. */
public final class WizardDiscoveryOperation {
    private static final ScheduledThreadPoolExecutor PROGRESS = progressExecutor();
    private final WizardOperationRepository operations = new WizardOperationRepository();

    private static ScheduledThreadPoolExecutor progressExecutor() {
        var executor = new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "dittoe-catalog-progress");
            thread.setDaemon(true);
            thread.setContextClassLoader(WizardDiscoveryOperation.class.getClassLoader());
            return thread;
        });
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    public JsonObject begin(JsonObject params) throws Exception {
        String customer = params.get("customer_id").getAsString();
        String request = UUID.fromString(params.get("operation_request_id").getAsString()).toString();
        JsonObject input = params.deepCopy();
        input.remove("operation_request_id");
        if (operations.begin(customer, request, "DISCOVERY", input, 1)) {
            try {
                WizardOperationExecutor.execute(() -> discover(customer, request, input));
            } catch (RuntimeException rejected) {
                operations.finish(customer, request, failed(request));
                throw rejected;
            }
        }
        JsonObject response = new JsonObject();
        response.addProperty("requestId", request);
        return response;
    }

    private void discover(String customer, String request, JsonObject input) {
        try {
            JsonObject catalog;
            try (ProgressReporter progress = new ProgressReporter(update -> recordProgress(customer, request, update))) {
                catalog = new DittoeResourceDiscoveryService().discover(input, progress);
            }
            JsonObject result = WizardOperationRepository.completion(request, true, null);
            result.addProperty("message", "Resource catalog loaded");
            result.addProperty("discoveredCount", catalog.getAsJsonArray("resources").size());
            result.add("discovery", catalog);
            operations.finish(customer, request, result);
        } catch (Exception failure) {
            LoggerFactory.getLogger(WizardDiscoveryOperation.class).error("Catalog discovery failed for {}", request, failure);
            try { operations.finish(customer, request, failed(request)); }
            catch (Exception unavailable) {
                LoggerFactory.getLogger(WizardDiscoveryOperation.class).error("Catalog receipt unavailable for {}", request, unavailable);
            }
        }
    }

    private static JsonObject failed(String request) {
        JsonObject result = WizardOperationRepository.completion(request, false, null);
        result.addProperty("message", "Resource discovery failed. Check connection access and server diagnostics.");
        return result;
    }

    private void recordProgress(String customer, String request, ResourceDiscoveryProgress progress) {
        try {
            operations.discoveryProgress(customer, request, progress.message(), progress.discoveredCount());
        } catch (Exception failure) {
            throw new IllegalStateException("Unable to record catalog progress", failure);
        }
    }

    /** Coalesce fast callbacks, but flush during a slow provider call, not only after it. */
    static final class ProgressReporter implements Consumer<ResourceDiscoveryProgress>, AutoCloseable {
        private final Consumer<ResourceDiscoveryProgress> persist;
        private final ScheduledFuture<?> scheduled;
        private ResourceDiscoveryProgress pending;
        private RuntimeException failure;

        ProgressReporter(Consumer<ResourceDiscoveryProgress> persist) {
            this.persist = persist;
            scheduled = PROGRESS.scheduleWithFixedDelay(this::flush, 0, 500, TimeUnit.MILLISECONDS);
        }

        @Override public synchronized void accept(ResourceDiscoveryProgress progress) {
            if (failure != null) throw new IllegalStateException("Catalog progress unavailable", failure);
            pending = progress;
        }

        private synchronized void flush() {
            if (pending == null || failure != null) return;
            try {
                persist.accept(pending);
                pending = null;
            } catch (Exception unavailable) {
                failure = new IllegalStateException("Unable to record catalog progress", unavailable);
            }
        }

        @Override public synchronized void close() {
            scheduled.cancel(false);
            flush();
            if (failure != null) throw failure;
        }
    }
}
