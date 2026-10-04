package com.everyarrow.eventengine.plugins.console.domain.logs;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads the controller-authored artifact location from an authorized execution record. */
public final class RecordedExecutionArtifacts {
    private RecordedExecutionArtifacts() { }

    public static Path logDirectory(Path root, JsonObject execution, String customerId, String projectId,
                                    String orchestrationId, String groupExecutionId, String pipelineId, String executionId)
            throws IOException {
        if (!customerId.equals(text(execution, "customer_id"))
                || !projectId.equals(text(execution, "project_id"))
                || !executionId.equals(text(execution, "id"))
                || !groupExecutionId.equals(text(execution, "parent_id"))) {
            throw new SecurityAccessDeniedException("Execution does not belong to the requested scope");
        }
        JsonObject custom = execution.has("custom_json_object") && execution.get("custom_json_object").isJsonObject()
                ? execution.getAsJsonObject("custom_json_object") : new JsonObject();
        JsonObject context = custom.has("execution_context") && custom.get("execution_context").isJsonObject()
                ? custom.getAsJsonObject("execution_context") : new JsonObject();
        String relative = text(context, "artifact_directory");
        if (relative == null) {
            throw new IllegalStateException("No log directory found: this execution has no recorded artifact location");
        }
        String[] parts = relative.split("/", -1);
        if (parts.length != 8 || !parts[0].equals("customers") || !parts[1].equals(customerId)
                || !parts[2].equals("orchestrations") || !parts[3].equals(orchestrationId)
                || !parts[4].equals(groupExecutionId) || !parts[5].equals("pipelines")
                || !parts[6].equals(pipelineId) || !parts[7].matches("[0-9]+")) {
            throw new SecurityAccessDeniedException("Recorded artifact directory does not match the execution scope");
        }
        Path directory = PipelineLogPathPolicy.resolveUnder(root, parts);
        Path logs = PipelineLogPathPolicy.resolveChild(directory, executionId);
        // Check existing ancestors too, so a not-yet-created child cannot hide a symlink escape.
        Path existing = logs;
        while (!Files.exists(existing) && existing.getParent() != null) existing = existing.getParent();
        Path expected = root.toRealPath().resolve(root.toAbsolutePath().normalize().relativize(existing.toAbsolutePath().normalize()));
        if (!existing.toRealPath().equals(expected)) {
            throw new SecurityAccessDeniedException("Artifact directory contains a symbolic link");
        }
        for (Path file : new Path[] {logs.resolve("dittoe-engine.log"), logs.resolve("write-error-rows.csv"), logs.resolve("dittoe-engine.error.log"),
                logs.resolve("summary.json"), directory.resolve("summary.json")}) {
            if (Files.isSymbolicLink(file)) throw new SecurityAccessDeniedException("Artifact file is a symbolic link");
        }
        return logs;
    }

    private static String text(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : null;
    }
}
