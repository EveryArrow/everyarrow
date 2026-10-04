package com.everyarrow.eventengine.plugins.swarm.actions;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.swarm.model.PerchHelper;
import com.everyarrow.eventengine.plugins.swarm.model.PerchHelper.UnitMetadata;
import com.everyarrow.eventengine.plugins.swarm.model.PerchRuntimeMetadata;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.google.gson.JsonObject;

import java.util.Objects;

public abstract class BaseAction {
    private final Engine engine;

    @FunctionalInterface
    protected interface ActionWork<T> {
        T execute() throws Exception;
    }

    protected record PerchScope(String executionId, boolean job, boolean task) {
    }

    protected BaseAction(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    protected final Engine engine() {
        return engine;
    }

    protected final <T> T trackAction(ServiceCall call, String actionName, ActionWork<T> work) throws Exception {
        ServiceCall safeCall = safeCall(call);
        PerchScope scope = startActionPerch(safeCall, actionName);
        Exception failure = null;
        try {
            return work.execute();
        } catch (Exception ex) {
            failure = ex;
            throw ex;
        } finally {
            endActionPerch(safeCall, scope, failure);
        }
    }

    protected PerchScope startActionPerch(ServiceCall call, String actionName) throws Exception {
        PerchHelper perch = perchHelper();
        String customerId = perch.customerId(call);
        UnitMetadata metadata = metadataFor(actionName);
        String jobExecutionId = metadataValue(call, PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID);

        if (!isBlank(jobExecutionId)) {
            String jobUnitId = perch.instrumentUnitIdForExecution(call, customerId, jobExecutionId);
            String taskUnitId = perch.resolveOrCreateTask(call, customerId, jobUnitId, actionName, metadata);
            String taskExecutionId = perch.startTask(call, customerId, taskUnitId, jobExecutionId);
            call.putMetadata(PerchRuntimeMetadata.TASK_EXECUTION_INSTANCE_ID, taskExecutionId);
            return new PerchScope(taskExecutionId, false, true);
        }

        String jobUnitId = perch.resolveOrCreateStandaloneJob(call, customerId, actionName, metadata);
        String standaloneJobExecutionId = perch.startJob(call, customerId, jobUnitId, null);
        call.putMetadata(PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID, standaloneJobExecutionId);
        return new PerchScope(standaloneJobExecutionId, true, false);
    }

    protected void endActionPerch(ServiceCall call, PerchScope scope, Exception failure) throws Exception {
        if (scope == null || isBlank(scope.executionId())) {
            return;
        }
        PerchHelper perch = perchHelper();
        if (scope.task()) {
            perch.endTask(call, scope.executionId(), failure);
        } else if (scope.job()) {
            perch.endJob(call, scope.executionId(), failure);
        }
    }

    protected JsonObject executeServiceType(ServiceCall parent, String serviceType, JsonObject params) throws Exception {
        ServiceCall child = new ServiceCall(engine);
        child.setType(serviceType);
        child.setParams(params == null ? new JsonObject() : params);
        child.setSource(ServiceCallSource.INTERNAL);
        if (parent != null) {
            child.setSecurityContext(parent.getSecurityContext());
            child.getMetadata().putAll(parent.getMetadata());
            child.putMetadata("parent.serviceCallId", parent.getId().toString());
        }
        ServiceCallResponse response = engine.execute(child);
        return response.getBody() != null && response.getBody().isJsonObject()
                ? response.getBody().getAsJsonObject()
                : new JsonObject();
    }

    protected PerchHelper perchHelper() {
        return new PerchHelper();
    }

    protected UnitMetadata metadataFor(String actionName) {
        return new UnitMetadata(
                PerchHelper.APPLICATION_DITTOE,
                PerchHelper.SYSTEM_EVERYARROW,
                actionName);
    }

    protected String metadataValue(ServiceCall call, String key) {
        if (call == null || call.getMetadata(key) == null) {
            return null;
        }
        String value = call.getMetadata(key).toString();
        return value.isBlank() ? null : value;
    }

    protected boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private ServiceCall safeCall(ServiceCall call) {
        if (call != null) {
            call.setEngine(engine);
            if (call.getParams() == null) {
                call.setParams(new JsonObject());
            }
            return call;
        }
        ServiceCall created = new ServiceCall(engine);
        created.setParams(new JsonObject());
        return created;
    }
}
