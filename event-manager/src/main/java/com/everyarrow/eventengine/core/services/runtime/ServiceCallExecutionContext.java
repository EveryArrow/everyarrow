package com.everyarrow.eventengine.core.services.runtime;

import com.everyarrow.eventengine.spi.handler.PluginExecutionException;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Per-call evidence and failure state shared between plugins and the execution pipeline. */
public final class ServiceCallExecutionContext {

    private final JsonObject evidence = new JsonObject();
    private PluginExecutionException recordedFailure;
    private com.everyarrow.eventengine.spi.model.UsagePurpose usagePurpose;

    /** Bound from the selected registry definition before hooks; never copied from a parent request. */
    public synchronized void bindUsagePurpose(com.everyarrow.eventengine.spi.model.UsagePurpose purpose) {
        var resolved = purpose == null ? com.everyarrow.eventengine.spi.model.UsagePurpose.OPERATION : purpose;
        if (usagePurpose != null && usagePurpose != resolved) {
            throw new IllegalStateException("Execution purpose is already bound");
        }
        usagePurpose = resolved;
    }

    public synchronized com.everyarrow.eventengine.spi.model.UsagePurpose usagePurpose() {
        return usagePurpose == null ? com.everyarrow.eventengine.spi.model.UsagePurpose.OPERATION : usagePurpose;
    }

    public synchronized void recordEvidence(String name, JsonElement value) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("evidence name is required");
        }
        evidence.add(name, value == null ? null : value.deepCopy());
    }

    public synchronized void recordFailure(PluginExecutionException failure) {
        if (failure == null) {
            throw new IllegalArgumentException("failure is required");
        }
        mergeEvidence(failure.getEvidence());
        if (recordedFailure == null) {
            recordedFailure = failure;
        } else if (recordedFailure != failure) {
            recordedFailure.addSuppressed(failure);
        }
    }

    public synchronized boolean hasRecordedFailure() {
        return recordedFailure != null;
    }

    public synchronized JsonObject evidenceSnapshot() {
        return evidence.deepCopy();
    }

    public synchronized void throwIfFailureRecorded() {
        if (recordedFailure != null) {
            throw recordedFailure;
        }
    }

    private void mergeEvidence(JsonObject additionalEvidence) {
        if (additionalEvidence == null) {
            return;
        }
        additionalEvidence.entrySet().forEach(entry -> evidence.add(entry.getKey(), entry.getValue().deepCopy()));
    }
}
