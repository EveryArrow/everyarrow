package com.everyarrow.eventengine.plugins.console.domain.logs;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class RecordedExecutionArtifactsTest {
    @TempDir Path root;
    private static final String DIRECTORY = "customers/customer/orchestrations/orchestration/group/pipelines/pipeline/1234";

    private JsonObject execution(String directory) {
        JsonObject execution = new JsonObject();
        execution.addProperty("id", "execution");
        execution.addProperty("customer_id", "customer");
        execution.addProperty("project_id", "project");
        execution.addProperty("parent_id", "group");
        JsonObject context = new JsonObject();
        if (directory != null) context.addProperty("artifact_directory", directory);
        JsonObject custom = new JsonObject();
        custom.add("execution_context", context);
        execution.add("custom_json_object", custom);
        return execution;
    }

    private Path resolve(JsonObject execution) throws Exception {
        return RecordedExecutionArtifacts.logDirectory(root, execution, "customer", "project", "orchestration", "group", "pipeline", "execution");
    }

    @Test void resolvesRecordedDirectoryWithoutRequiringFilesOrTimestampReconstruction() throws Exception {
        assertEquals(root.resolve(DIRECTORY).resolve("execution"), resolve(execution(DIRECTORY)));
    }

    @Test void reportsMissingHistoricalLocationWithoutScanning() {
        assertThrows(IllegalStateException.class, () -> resolve(execution(null)));
    }

    @Test void rejectsWrongScopeAndTraversal() {
        for (String field : new String[] {"id", "customer_id", "project_id", "parent_id"}) {
            JsonObject execution = execution(DIRECTORY);
            execution.addProperty(field, "other");
            assertThrows(SecurityAccessDeniedException.class, () -> resolve(execution));
        }
        for (String directory : new String[] {"/" + DIRECTORY, "../" + DIRECTORY,
                DIRECTORY.replace("/pipeline/", "/other/"), DIRECTORY.replace("/1234", "/.."),
                DIRECTORY.replace("/orchestration/", "/other/")}) {
            assertThrows(SecurityAccessDeniedException.class, () -> resolve(execution(directory)));
        }
    }
}
