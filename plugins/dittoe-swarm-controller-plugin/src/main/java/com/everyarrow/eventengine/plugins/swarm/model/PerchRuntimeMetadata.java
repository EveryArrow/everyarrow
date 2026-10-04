package com.everyarrow.eventengine.plugins.swarm.model;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonObject;

public final class PerchRuntimeMetadata {

    public static final String JOB_GROUP_EXECUTION_INSTANCE_ID = "perch.jobGroupExecutionId";
    public static final String JOB_EXECUTION_INSTANCE_ID = "perch.jobExecutionId";
    public static final String TASK_EXECUTION_INSTANCE_ID = "perch.taskExecutionId";

    private PerchRuntimeMetadata() {
    }

    public static JsonObject toJson(ServiceCall call) {
        JsonObject json = new JsonObject();
        addIfPresent(json, "jobGroupExecutionId", call, JOB_GROUP_EXECUTION_INSTANCE_ID);
        addIfPresent(json, "jobExecutionId", call, JOB_EXECUTION_INSTANCE_ID);
        addIfPresent(json, "taskExecutionId", call, TASK_EXECUTION_INSTANCE_ID);
        return json;
    }

    private static void addIfPresent(JsonObject json, String fieldName, ServiceCall call, String metadataKey) {
        if (json == null || call == null || metadataKey == null) {
            return;
        }
        Object value = call.getMetadata(metadataKey);
        if (value == null) {
            return;
        }
        String text = value.toString();
        if (!text.isBlank()) {
            json.addProperty(fieldName, text);
        }
    }
}