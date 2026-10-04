package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.swarm.model.PerchHelper;
import com.everyarrow.eventengine.plugins.swarm.model.PerchHelper.UnitMetadata;
import com.everyarrow.eventengine.plugins.swarm.model.PerchRuntimeMetadata;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Objects;

public abstract class BaseProcessor implements ServiceCallHandler {
    private final Engine engine;

    @FunctionalInterface
    protected interface ProcessorWork {
        JsonElement execute(ServiceCall call) throws Exception;
    }

    protected record PerchScope(
            String groupUnitId,
            String groupExecutionId,
            boolean startedGroup,
            String jobUnitId,
            String jobExecutionId,
            boolean startedJob) {
    }

    protected BaseProcessor(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    protected final Engine engine() {
        return engine;
    }

    @Override
    public JsonElement execute(JsonObject params, String type, String source) throws Exception {
        ServiceCall call = new ServiceCall(engine);
        call.setParams(safeParams(params));
        call.setType(type);
        call.setSource(ServiceCallSource.INTERNAL);
        return execute(call);
    }

    public abstract JsonElement execute(ServiceCall call) throws Exception;

    protected final JsonElement trackProcessor(ServiceCall call, ProcessorWork work) throws Exception {
        ServiceCall safeCall = safeCall(call);
        PerchScope scope = startProcessorPerch(safeCall);
        Exception failure = null;
        try {
            JsonElement result = work.execute(safeCall);
            return addPerchResponse(result, safeCall);
        } catch (Exception ex) {
            failure = ex;
            throw ex;
        } finally {
            endProcessorPerch(safeCall, scope, failure);
        }
    }

    protected PerchScope startProcessorPerch(ServiceCall call) throws Exception {
        PerchHelper perch = perchHelper();
        String customerId = perch.customerId(call);
        UnitMetadata metadata = metadataFor(call);
        String groupExecutionId = metadataValue(call, PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID);
        String groupUnitId;
        boolean startedGroup = false;

        if (isBlank(groupExecutionId)) {
            groupUnitId = perch.resolveOrCreateGroup(call, customerId, groupName(call), metadata);
            groupExecutionId = perch.startGroup(call, customerId, groupUnitId);
            call.putMetadata(PerchRuntimeMetadata.JOB_GROUP_EXECUTION_INSTANCE_ID, groupExecutionId);
            startedGroup = true;
        } else {
            groupUnitId = perch.instrumentUnitIdForExecution(call, customerId, groupExecutionId);
        }

        String jobUnitId = perch.resolveOrCreateJob(call, customerId, groupUnitId, processorJobName(call), metadata);
        String jobExecutionId = perch.startJob(call, customerId, jobUnitId, groupExecutionId);
        call.putMetadata(PerchRuntimeMetadata.JOB_EXECUTION_INSTANCE_ID, jobExecutionId);

        return new PerchScope(groupUnitId, groupExecutionId, startedGroup, jobUnitId, jobExecutionId, true);
    }

    protected void endProcessorPerch(ServiceCall call, PerchScope scope, Exception failure) throws Exception {
        if (scope == null) {
            return;
        }
        PerchHelper perch = perchHelper();
        Exception pending = null;
        if (scope.startedJob() && !isBlank(scope.jobExecutionId())) {
            try {
                perch.endJob(call, scope.jobExecutionId(), failure);
            } catch (Exception ex) {
                pending = ex;
            }
        }
        if (scope.startedGroup() && !isBlank(scope.groupExecutionId())) {
            try {
                perch.endGroup(call, scope.groupExecutionId(), failure);
            } catch (Exception ex) {
                if (pending == null) {
                    pending = ex;
                }
            }
        }
        if (failure == null && pending != null) {
            throw pending;
        }
    }

    protected PerchHelper perchHelper() {
        return new PerchHelper();
    }

    protected JsonObject safeParams(JsonObject params) {
        return params == null ? new JsonObject() : params;
    }

    protected String processorName() {
        return getClass().getSimpleName();
    }

    protected String groupName(ServiceCall call) {
        return namePart(call) + ".group";
    }

    protected String processorJobName(ServiceCall call) {
        return namePart(call) + "." + processorName();
    }

    protected JsonObject addPerchResponse(JsonElement result, ServiceCall call) {
        JsonObject body = result != null && result.isJsonObject() ? result.getAsJsonObject() : new JsonObject();
        body.add("perch", PerchRuntimeMetadata.toJson(call));
        return body;
    }

    protected UnitMetadata metadataFor(ServiceCall call) {
        if (call != null && call.getEngine() != null && call.getType() != null) {
            ServiceCallDefinition def = call.getEngine().getRegistry().getDefinition(call.getType());
            if (def != null && def.getAnnotations() != null && def.getAnnotations().monitored != null) {
                ServiceCallDefinition.MonitoredMeta perch = def.getAnnotations().monitored;
                return new UnitMetadata(
                    defaultIfBlank(perch.application, defaultPerchApplicationName()),
                    defaultIfBlank(perch.system, defaultPerchSystemName()),
                        defaultIfBlank(perch.description, defaultPerchDescription()));
            }
        }
        return new UnitMetadata(defaultPerchApplicationName(), defaultPerchSystemName(), defaultPerchDescription());
    }

    protected String defaultPerchApplicationName() {
        return PerchHelper.APPLICATION_DITTOE;
    }

    protected String defaultPerchSystemName() {
        return PerchHelper.SYSTEM_EVERYARROW;
    }

    protected String defaultPerchDescription() {
        return processorName();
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
        if (call == null) {
            ServiceCall created = new ServiceCall(engine);
            created.setParams(new JsonObject());
            return created;
        }
        call.setEngine(engine);
        call.setParams(safeParams(call.getParams()));
        return call;
    }

    private String namePart(ServiceCall call) {
        String type = call == null ? null : call.getType();
        String trimmedType = type == null ? null : type.trim();
        return isBlank(trimmedType) ? processorName() : trimmedType;
    }

    private String defaultIfBlank(String value, String fallback) {
        return isBlank(value) ? fallback : value;
    }
}
