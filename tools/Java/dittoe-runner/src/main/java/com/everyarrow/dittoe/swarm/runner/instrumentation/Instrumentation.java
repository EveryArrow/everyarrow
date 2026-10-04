package com.everyarrow.dittoe.swarm.runner.instrumentation;

import com.everyarrow.dittoe.swarm.runner.utils.ConfigUtils;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.everyarrow.dittoe.schema.PipelineMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class Instrumentation {
    public static final String PIPELINE_QUEUED_TASK = "Pipeline Queued";
    static final String APPLICATION_DITTOE = "DITTOE";
    static final String SYSTEM_EVERYARROW = "EveryArrow";

    private static final Logger logger = LoggerFactory.getLogger(Instrumentation.class);

    private final List<Pipeline> pipelineInstrumentations = new ArrayList<>();
    private final String groupId;
    private final List<PipelineMetadata> pipelineMetadatas = new ArrayList<>();
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final Gson gson = new Gson();

    private String customerId;
    private String projectId;
    private String groupInstrumentationId;
    private String groupExecutionId;
    private String userId;
    private String instrumentationApiKey;
    private String instrumentationUri;
    private String runtimeEnvironment;

    public Instrumentation(String groupId) {
        this.groupId = groupId;
    }

    public String getGroupId() {
        return groupId;
    }

    public List<PipelineMetadata> getPipelineMetadatas() {
        return pipelineMetadatas;
    }

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public String getProjectId() {
        return projectId;
    }

    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getGroupInstrumentationId() {
        return groupInstrumentationId;
    }

    public void setGroupInstrumentationId(String groupInstrumentationId) {
        this.groupInstrumentationId = groupInstrumentationId;
    }

    public List<Pipeline> getPipelineInstrumentations() {
        return pipelineInstrumentations;
    }

    public String getGroupExecutionId() {
        return groupExecutionId;
    }

    public void setGroupExecutionId(String groupExecutionId) {
        this.groupExecutionId = groupExecutionId;
    }

    public void endTask(String pipelineId, String taskName) throws IOException {
        Task taskInstrumentation = findTask(pipelineId, taskName);
        if (taskInstrumentation == null || taskInstrumentation.getExecutionId() == null) {
            logger.warn("No task execution ID found for pipeline={} task={}, skipping endTask", pipelineId, taskName);
            return;
        }

        JsonObject params = new JsonObject();
        params.addProperty("task_execution_id", taskInstrumentation.getExecutionId());
        sendEvent("end_task", params);
    }

    public void initializeEventClient(String instrumentationApiKey) {
        this.instrumentationUri = ConfigUtils.getConfig().getInstrumentationUri();
        this.instrumentationApiKey = instrumentationApiKey;
        this.runtimeEnvironment = System.getenv("EA_PERCH_RUNTIME_ENV");
        logger.debug("Instrumentation URI={}, runtimeEnv={}", instrumentationUri, runtimeEnvironment);
    }

    /** Admission is a synchronous, tenant-scoped registry call, never a heartbeat. */
    public boolean claimRunnerAttempt(String pipelineId, String attemptId, String instanceId, String provider)
            throws IOException {
        JsonObject params = new JsonObject();
        params.addProperty("customer_id", customerId);
        params.addProperty("project_id", projectId);
        params.addProperty("group_id", groupId);
        params.addProperty("pipeline_id", pipelineId);
        params.addProperty("group_execution_id", groupExecutionId);
        params.addProperty("pipeline_execution_id", attemptId);
        params.addProperty("instance_id", instanceId);
        params.addProperty("instance_provider", provider);
        JsonObject result = sendEvent("claim_runner_attempt", params);
        if (!result.has("success") || !result.get("success").getAsBoolean() || !result.has("accepted")) {
            throw new IOException("Runner admission did not return a definitive result");
        }
        return result.get("accepted").getAsBoolean();
    }

    public void handleEngineEvent(String pipelineId, String rawEventLine) {
        try {
            JsonObject event = JsonParser.parseString(rawEventLine).getAsJsonObject();
            String type = event.get("type").getAsString();
            JsonObject payload = event.has("payload") && event.get("payload").isJsonObject()
                    ? event.getAsJsonObject("payload")
                    : new JsonObject();

            switch (type) {
                case "task_start" -> onTaskStart(pipelineId, payload);
                case "task_end" -> onTaskEnd(pipelineId, payload);
                case "task_messages" -> onTaskMessages(pipelineId, payload);
                case "task_statistics" -> onTaskStatistics(pipelineId, payload);
                case "job_statistics" -> onJobStatistics(pipelineId, payload);
                default -> logger.warn("Ignoring unknown engine instrumentation event type={}", type);
            }
        } catch (Exception e) {
            logger.error("Failed to process engine instrumentation event for pipeline {}: {}", pipelineId, e.getMessage(), e);
        }
    }

    private void onTaskStart(String pipelineId, JsonObject payload) throws IOException {
        String taskName = requiredString(payload, "taskName");
        String description = optionalString(payload, "description");
        Pipeline pipeline = findPipeline(pipelineId);
        if (pipeline == null) {
            logger.warn("No pipeline instrumentation found for metadataId={}, skipping task start for {}", pipelineId, taskName);
            return;
        }
        if (pipeline.getInstrumentationId() == null || pipeline.getExecutionId() == null) {
            logger.warn("Pipeline instrumentation incomplete for metadataId={}, skipping task start for {}", pipelineId, taskName);
            return;
        }

        Task task = pipeline.getTasks().get(taskName);
        if (task == null || task.getInstrumentationId() == null) {
            String taskUnitId = resolveOrCreateTask(pipeline, taskName, description);
            task = new Task(taskUnitId, null);
            pipeline.getTasks().put(taskName, task);
        }

        String taskExecutionId = startTask(task.getInstrumentationId(), pipeline.getExecutionId());
        task.setExecutionId(taskExecutionId);
    }

    private void onTaskEnd(String pipelineId, JsonObject payload) throws IOException {
        String taskName = requiredString(payload, "taskName");
        Task task = findTask(pipelineId, taskName);
        if (task == null || task.getExecutionId() == null) {
            logger.warn("No running task execution found for pipeline={} task={}, skipping task_end", pipelineId, taskName);
            return;
        }

        JsonObject params = new JsonObject();
        params.addProperty("task_execution_id", task.getExecutionId());
        String exception = optionalString(payload, "exception");
        if (exception != null) {
            params.addProperty("exception", exception);
        }
        sendEvent("end_task", params);
        task.setExecutionId(null);
    }

    private void onTaskMessages(String pipelineId, JsonObject payload) throws IOException {
        String taskName = requiredString(payload, "taskName");
        Task task = findTask(pipelineId, taskName);
        if (task == null || task.getExecutionId() == null) {
            logger.warn("No running task execution found for pipeline={} task={}, skipping task_messages", pipelineId, taskName);
            return;
        }

        JsonObject params = new JsonObject();
        params.addProperty("execution_id", task.getExecutionId());
        params.add("messages", payload.getAsJsonArray("messages"));
        sendEvent("add_messages_to_task", params);
    }

    private void onTaskStatistics(String pipelineId, JsonObject payload) throws IOException {
        String taskName = requiredString(payload, "taskName");
        Task task = findTask(pipelineId, taskName);
        if (task == null || task.getExecutionId() == null) {
            logger.warn("No running task execution found for pipeline={} task={}, skipping task_statistics", pipelineId, taskName);
            return;
        }

        JsonObject params = new JsonObject();
        params.addProperty("execution_id", task.getExecutionId());
        params.add("statistics", payload.getAsJsonObject("statistics"));
        sendEvent("add_statistics_to_task", params);
    }

    private void onJobStatistics(String pipelineId, JsonObject payload) throws IOException {
        Pipeline pipeline = findPipeline(pipelineId);
        if (pipeline == null || pipeline.getExecutionId() == null) {
            logger.warn("No pipeline execution found for metadataId={}, skipping job_statistics", pipelineId);
            return;
        }

        JsonObject params = new JsonObject();
        params.addProperty("execution_id", pipeline.getExecutionId());
        params.add("statistics", payload.getAsJsonObject("statistics"));
        sendEvent("add_statistics_to_job", params);
    }

    public void publishExecutionSummary(String pipelineId, JsonObject statistics) throws IOException {
        JsonObject payload = new JsonObject();
        payload.add("statistics", statistics.deepCopy());
        onJobStatistics(pipelineId, payload);
    }

    private String resolveOrCreateTask(Pipeline pipeline, String taskName, String description) throws IOException {
        JsonObject lookup = new JsonObject();
        addIfNotBlank(lookup, "customer_id", customerId);
        addIfNotBlank(lookup, "job_id", pipeline.getInstrumentationId());
        lookup.addProperty("task_name", taskName);

        JsonObject existing = sendEvent("get_task_by_name", lookup);
        String existingId = firstText(existing, "task_id");
        if (existingId != null) {
            return existingId;
        }

        JsonObject create = new JsonObject();
        addIfNotBlank(create, "customer_id", customerId);
        addIfNotBlank(create, "job_id", pipeline.getInstrumentationId());
        create.addProperty("name", taskName);
        create.addProperty("description", description == null ? taskName : description);
        create.addProperty("enabled", true);
        addPerchDomainNames(create);
        if (runtimeEnvironment != null && !runtimeEnvironment.isBlank()) {
            create.addProperty("environment", runtimeEnvironment);
        }

        JsonObject created = sendEvent("create_task", create);
        String createdId = firstText(created, "task_id");
        if (createdId == null) {
            throw new IOException("Task creation response missing task_id for " + taskName);
        }
        return createdId;
    }

    static void addPerchDomainNames(JsonObject params) {
        params.addProperty("application_name", APPLICATION_DITTOE);
        params.addProperty("system_name", SYSTEM_EVERYARROW);
    }

    private String startTask(String taskId, String parentExecutionId) throws IOException {
        JsonObject params = new JsonObject();
        params.addProperty("task_id", taskId);
        if (parentExecutionId != null && !parentExecutionId.isBlank()) {
            params.addProperty("parent_id", parentExecutionId);
        }
        if (runtimeEnvironment == null || runtimeEnvironment.isBlank()) {
            throw new IOException("EA_PERCH_RUNTIME_ENV is required for runner instrumentation");
        }
        params.addProperty("runtime_env", runtimeEnvironment);
        params.addProperty("custom_json_object", buildCustomJson().toString());

        JsonObject result = sendEvent("start_task", params);
        String executionId = firstText(result, "task_execution_id");
        if (executionId == null) {
            throw new IOException("Task start response missing task_execution_id for taskId=" + taskId);
        }
        return executionId;
    }

    private JsonObject buildCustomJson() {
        JsonObject customJson = new JsonObject();
        JsonObject actor = new JsonObject();
        addIfNotBlank(actor, "customer_id", customerId);
        addIfNotBlank(actor, "user_id", userId);
        if (actor.size() > 0) {
            customJson.add("actor", actor);
        }
        return customJson;
    }

    private JsonObject sendEvent(String type, JsonObject params) throws IOException {
        String uri = instrumentationUri;
        if (!uri.endsWith("/")) {
            uri += "/";
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("type", type);
        payload.add("params", params);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(uri + "event"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("X-API-Key", instrumentationApiKey != null ? instrumentationApiKey : "")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(payload)))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("Instrumentation event failed with status "
                        + response.statusCode() + ": " + response.body());
            }
            String body = response.body();
            if (body == null || body.isBlank()) {
                return new JsonObject();
            }
            return unwrap(JsonParser.parseString(body));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted sending instrumentation event", e);
        }
    }

    private JsonObject unwrap(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return new JsonObject();
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            return unwrap(JsonParser.parseString(element.getAsString()));
        }
        if (!element.isJsonObject()) {
            return new JsonObject();
        }

        JsonObject object = element.getAsJsonObject();
        if (object.has("data")) {
            return unwrap(object.get("data"));
        }
        if (object.has("result")) {
            return unwrap(object.get("result"));
        }
        if (object.has("response")) {
            return unwrap(object.get("response"));
        }
        return object;
    }

    private Pipeline findPipeline(String pipelineId) {
        return this.getPipelineInstrumentations().stream()
                .filter(pipeline -> pipelineId.equals(pipeline.getMetadataId()))
                .findFirst()
                .orElse(null);
    }

    private Task findTask(String pipelineId, String taskName) {
        Pipeline pipeline = findPipeline(pipelineId);
        if (pipeline == null) {
            return null;
        }
        return pipeline.getTasks().get(taskName);
    }

    private String requiredString(JsonObject object, String property) throws IOException {
        String value = optionalString(object, property);
        if (value == null) {
            throw new IOException("Instrumentation event missing " + property);
        }
        return value;
    }

    private String optionalString(JsonObject object, String property) {
        if (object == null || !object.has(property) || object.get(property).isJsonNull()) {
            return null;
        }
        String value = object.get(property).getAsString();
        return value == null || value.isBlank() ? null : value;
    }

    private String firstText(JsonObject object, String property) {
        String direct = optionalString(object, property);
        if (direct != null) {
            return direct;
        }
        if (object.has("data") && object.get("data").isJsonObject()) {
            return firstText(object.getAsJsonObject("data"), property);
        }
        if (object.has("result") && object.get("result").isJsonObject()) {
            return firstText(object.getAsJsonObject("result"), property);
        }
        return null;
    }

    private void addIfNotBlank(JsonObject object, String property, String value) {
        if (value != null && !value.isBlank()) {
            object.addProperty(property, value);
        }
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }
}
