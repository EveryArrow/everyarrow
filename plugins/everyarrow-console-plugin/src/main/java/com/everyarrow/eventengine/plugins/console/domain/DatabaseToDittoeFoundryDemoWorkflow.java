package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Coordinates one demonstrable database-to-DITTOE-and-Foundry run while delegating all
 * product behavior to the existing Console, DITTOE, and Foundry services.
 */
public final class DatabaseToDittoeFoundryDemoWorkflow {
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final Operations operations;
    private final DatabaseToDittoeFoundryPipelinePlanner pipelinePlanner;

    public DatabaseToDittoeFoundryDemoWorkflow(Operations operations) {
        this(operations, new DatabaseToDittoeFoundryPipelinePlanner());
    }

    DatabaseToDittoeFoundryDemoWorkflow(
            Operations operations,
            DatabaseToDittoeFoundryPipelinePlanner pipelinePlanner) {
        this.operations = Objects.requireNonNull(operations, "operations is required");
        this.pipelinePlanner = Objects.requireNonNull(pipelinePlanner, "pipelinePlanner is required");
    }

    public JsonObject run(ServiceCall parentCall) {
        JsonObject params = parentCall.getParams();
        String runId = UUID.randomUUID().toString();
        JsonObject result = baseResult(runId);
        JsonArray completedSteps = result.getAsJsonArray("completed_steps");
        JsonObject artifacts = result.getAsJsonObject("artifacts");

        try {
            String customerId = requiredString(params, "customer_id");
            String runName = requiredString(params, "name");
            String targetSchema = safeIdentifier(
                    optionalString(params, "target_schema", "ea_demo_" + runId.replace("-", "").substring(0, 8)),
                    "target_schema");
            String perchEnvironment = requiredString(params, "perch_environment");
            JsonObject sourceSpec = requiredObject(params, "source_connection").deepCopy();
            JsonObject targetSpec = requiredObject(params, "target_connection").deepCopy();
            JsonObject modelSpec = requiredObject(params, "model");

            if (!hasSupportedServerId(sourceSpec) || !hasSupportedServerId(targetSpec)) {
                JsonObject catalogParams = new JsonObject();
                catalogParams.addProperty("customer_id", customerId);
                JsonObject catalogResult = operations.foundryQuery(
                        parentCall, "get_supported_servers_with_properties", catalogParams);
                requireSuccessfulFoundryResult(
                        catalogResult, "Installed server catalog lookup failed");
                JsonArray supportedServers = unwrapArray(catalogResult);
                sourceSpec.addProperty(
                        "supported_server_id", resolveSupportedServerId(sourceSpec, supportedServers));
                targetSpec.addProperty(
                        "supported_server_id", resolveSupportedServerId(targetSpec, supportedServers));
                addStep(completedSteps, "connections.resolve",
                        "Resolved connection types from the installed server catalog");
            }

            JsonObject sourceServer = buildServer(sourceSpec, 0, null);
            JsonObject targetServer = buildServer(targetSpec, 0, targetSchema);

            JsonObject sourceTest = operations.foundryEvent(
                    parentCall, "test_connection", objectWithServer(sourceServer));
            requireSuccessfulFoundryResult(sourceTest, "Source connection test failed");
            JsonObject targetTest = operations.foundryEvent(
                    parentCall, "test_connection", objectWithServer(targetServer));
            requireSuccessfulFoundryResult(targetTest, "Target connection test failed");
            addStep(completedSteps, "connections.test", "Both source and target connections succeeded");

            int sourceConnectionId = createConnection(parentCall, customerId, sourceSpec);
            int targetConnectionId = createConnection(parentCall, customerId, targetSpec);
            sourceServer.addProperty("id", sourceConnectionId);
            targetServer.addProperty("id", targetConnectionId);
            artifacts.addProperty("source_connection_id", sourceConnectionId);
            artifacts.addProperty("target_connection_id", targetConnectionId);
            addStep(completedSteps, "connections.create", "Saved source and target connections");

            JsonObject validationParams = new JsonObject();
            validationParams.addProperty("customer_id", customerId);
            validationParams.addProperty("dialect", requiredString(modelSpec, "dialect"));
            validationParams.addProperty("ddl_text", requiredString(modelSpec, "ddl_text"));
            JsonObject validation = operations.validateModel(parentCall, validationParams);
            if (!validation.has("success") || !validation.get("success").getAsBoolean()) {
                throw new IllegalArgumentException(
                        "Model DDL is invalid: " + validationErrors(validation));
            }
            addStep(completedSteps, "model.validate", "Validated DDL and foreign-key metadata");

            JsonObject createModelParams = validationParams.deepCopy();
            createModelParams.addProperty("name", requiredString(modelSpec, "name"));
            createModelParams.addProperty("description", optionalString(modelSpec, "description", ""));
            createModelParams.addProperty("customer_server_id", targetConnectionId);
            createModelParams.addProperty("validation_status", "valid");
            createModelParams.add("field_metadata", validation.getAsJsonArray("field_metadata").deepCopy());
            createModelParams.add("model_definition", validation.getAsJsonObject("model_definition").deepCopy());
            JsonObject model = operations.createModel(parentCall, createModelParams);
            String modelId = requiredString(model, "id");
            artifacts.addProperty("model_id", modelId);
            addStep(completedSteps, "model.create", "Created the versioned data model");

            JsonObject projectParams = new JsonObject();
            projectParams.addProperty("customer_id", customerId);
            projectParams.addProperty(
                    "project_name",
                    optionalString(params, "foundry_project_name", runName + " API"));
            projectParams.addProperty("customer_server_id", targetConnectionId);
            projectParams.addProperty("model_id", modelId);
            projectParams.addProperty("schema", targetSchema);
            if (params.has("table_functions") && params.get("table_functions").isJsonObject()) {
                projectParams.add("table_functions", params.get("table_functions").deepCopy());
            }
            JsonObject project = operations.foundryEvent(
                    parentCall, "create_foundry_project", projectParams);
            requireSuccessfulFoundryResult(project, "Foundry project creation failed");
            String projectId = requiredString(project, "id");
            artifacts.addProperty("foundry_project_id", projectId);

            JsonObject generationParams = new JsonObject();
            generationParams.addProperty("customer_id", customerId);
            generationParams.addProperty("project_id", projectId);
            JsonObject generation = operations.foundryEvent(
                    parentCall, "generate_foundry_api", generationParams);
            requireSuccessfulFoundryResult(generation, "Foundry API generation failed");
            int endpointCount = optionalInt(generation, "endpoints_count", 0);
            artifacts.addProperty("foundry_endpoint_count", endpointCount);
            artifacts.addProperty("foundry_schema", targetSchema);
            artifacts.addProperty("foundry_documentation_artifact", "postman_collection");
            addStep(completedSteps, "foundry.generate", "Materialized the model and generated "
                    + endpointCount + " API endpoints with an executable Postman collection");

            JsonObject discoveryParams = objectWithServer(sourceServer);
            discoveryParams.addProperty("customer_id", customerId);
            JsonObject discovered = operations.foundryQuery(
                    parentCall, "get_server_resources", discoveryParams);
            requireSuccessfulFoundryResult(discovered, "Source resource discovery failed");
            JsonArray sourceResources = unwrapArray(discovered);
            JsonObject tableMappings = params.has("table_mappings")
                    && params.get("table_mappings").isJsonObject()
                    ? params.getAsJsonObject("table_mappings")
                    : new JsonObject();
            JsonArray pipelineMetadataList = pipelinePlanner.plan(
                    sourceResources,
                    sourceServer,
                    targetServer,
                    validation.getAsJsonObject("model_definition"),
                    tableMappings,
                    runName);
            addStep(completedSteps, "dittoe.plan", "Created " + pipelineMetadataList.size()
                    + " PMDs from discovered resources");

            JsonObject orchestrationParams = new JsonObject();
            orchestrationParams.addProperty("customer_id", customerId);
            orchestrationParams.addProperty("project_id", projectId);
            orchestrationParams.addProperty(
                    "name",
                    optionalString(params, "orchestration_name", runName + " DITTOE"));
            orchestrationParams.addProperty(
                    "description",
                    "Database-to-DITTOE-and-Foundry orchestration generated by ea.exe");
            orchestrationParams.addProperty("source_server_id", sourceConnectionId);
            orchestrationParams.addProperty("target_server_id", targetConnectionId);
            orchestrationParams.addProperty("perch_environment", perchEnvironment);
            orchestrationParams.addProperty("is_created_by_system", false);
            if (parentCall.getSecurityContext() != null
                    && parentCall.getSecurityContext().getPrincipalId() != null) {
                orchestrationParams.addProperty(
                        "principalId", parentCall.getSecurityContext().getPrincipalId());
            }
            orchestrationParams.add("pipeline_metadata_list", pipelineMetadataList);

            JsonObject orchestration = operations.createOrchestration(parentCall, orchestrationParams);
            String orchestrationId = requiredString(orchestration, "pipeline_metadata_group_id");
            artifacts.addProperty("orchestration_id", orchestrationId);
            if (orchestration.has("dependencies")) {
                artifacts.add("dependencies", orchestration.get("dependencies").deepCopy());
            }
            if (orchestration.has("execution_order")) {
                artifacts.add("execution_order", orchestration.get("execution_order").deepCopy());
            }
            addStep(completedSteps, "dittoe.create",
                    "Saved the FK-ordered DITTOE orchestration");

            result.addProperty("success", true);
            result.addProperty("status", "ready");
            return result;
        } catch (Exception error) {
            result.addProperty("success", false);
            result.addProperty("status", "failed");
            JsonObject failure = new JsonObject();
            failure.addProperty("code", "DATABASE_TO_DITTOE_FOUNDRY_DEMO_FAILED");
            failure.addProperty("message", safeMessage(error));
            result.add("error", failure);
            return result;
        }
    }

    private int createConnection(ServiceCall parentCall, String customerId, JsonObject specification)
            throws Exception {
        JsonObject connectionParams = new JsonObject();
        connectionParams.addProperty("customer_id", customerId);
        connectionParams.addProperty("name", requiredString(specification, "name"));
        connectionParams.addProperty(
                "supported_server_id", requiredInt(specification, "supported_server_id"));
        connectionParams.add(
                "connection_properties",
                canonicalConnectionProperties(specification));
        JsonObject created = operations.foundryEvent(
                parentCall, "create_customer_server", connectionParams);
        requireSuccessfulFoundryResult(created, "Connection creation failed");
        return requiredInt(created, "id");
    }

    private JsonObject buildServer(JsonObject specification, int id, String schema) {
        JsonObject server = new JsonObject();
        String type = requiredString(specification, "type");
        String supportedServerName = requiredString(specification, "supported_server_name");
        JsonObject details = canonicalConnectionProperties(specification);
        String detailKey = type.toLowerCase(Locale.ROOT) + "Type";
        String concreteType = supportedServerName.endsWith("Server")
                ? supportedServerName
                : supportedServerName + "Server";
        details.addProperty(detailKey, concreteType);
        if (schema != null) {
            details.addProperty("schema", schema);
        }
        server.addProperty("id", id);
        server.addProperty("name", requiredString(specification, "name"));
        server.addProperty("type", type);
        server.add("connectionDetails", details);
        server.add("additionalProperties", new JsonObject());
        return server;
    }

    private JsonObject canonicalConnectionProperties(JsonObject specification) {
        JsonObject details = requiredObject(specification, "connection_properties").deepCopy();
        if ((!details.has("user") || details.get("user").isJsonNull()
                || details.get("user").getAsString().isBlank())
                && details.has("username") && !details.get("username").isJsonNull()) {
            details.add("user", details.get("username").deepCopy());
        }
        details.remove("username");
        return details;
    }

    private JsonObject objectWithServer(JsonObject server) {
        JsonObject params = new JsonObject();
        params.add("server", server.deepCopy());
        return params;
    }

    private boolean hasSupportedServerId(JsonObject specification) {
        return specification.has("supported_server_id")
                && !specification.get("supported_server_id").isJsonNull();
    }

    private int resolveSupportedServerId(JsonObject specification, JsonArray supportedServers) {
        if (hasSupportedServerId(specification)) {
            return specification.get("supported_server_id").getAsInt();
        }
        String requestedName = requiredString(specification, "supported_server_name");
        for (JsonElement element : supportedServers) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject server = element.getAsJsonObject();
            if (server.has("name")
                    && !server.get("name").isJsonNull()
                    && requestedName.equalsIgnoreCase(server.get("name").getAsString())
                    && server.has("id")
                    && !server.get("id").isJsonNull()) {
                return server.get("id").getAsInt();
            }
        }
        throw new IllegalArgumentException(
                "Supported server '" + requestedName + "' is not installed");
    }

    private JsonObject baseResult(String runId) {
        JsonObject result = new JsonObject();
        result.addProperty("run_id", runId);
        result.addProperty("status", "running");
        result.add("completed_steps", new JsonArray());
        result.add("artifacts", new JsonObject());
        return result;
    }

    private void addStep(JsonArray completedSteps, String step, String message) {
        JsonObject completed = new JsonObject();
        completed.addProperty("step", step);
        completed.addProperty("status", "completed");
        completed.addProperty("message", message);
        completedSteps.add(completed);
    }

    private void requireSuccessfulFoundryResult(JsonObject result, String message) {
        if (result != null && result.has("success") && !result.get("success").getAsBoolean()) {
            throw new IllegalStateException(message + ": "
                    + optionalString(result, "message", "unknown error"));
        }
    }

    private JsonArray unwrapArray(JsonObject result) {
        if (result == null) {
            return new JsonArray();
        }
        if (result.has("data") && result.get("data").isJsonArray()) {
            return result.getAsJsonArray("data");
        }
        for (String key : new String[]{"resources", "items"}) {
            if (result.has(key) && result.get(key).isJsonArray()) {
                return result.getAsJsonArray(key);
            }
        }
        return new JsonArray();
    }

    private String validationErrors(JsonObject validation) {
        if (validation.has("errors") && validation.get("errors").isJsonArray()) {
            StringBuilder errors = new StringBuilder();
            for (JsonElement error : validation.getAsJsonArray("errors")) {
                if (!errors.isEmpty()) {
                    errors.append("; ");
                }
                errors.append(error.getAsString());
            }
            return errors.toString();
        }
        return optionalString(validation, "validation_error", "unknown validation error");
    }

    private JsonObject requiredObject(JsonObject object, String key) {
        if (object == null || !object.has(key) || !object.get(key).isJsonObject()) {
            throw new IllegalArgumentException("Missing required object: " + key);
        }
        return object.getAsJsonObject(key);
    }

    private String requiredString(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()
                || object.get(key).getAsString().isBlank()) {
            throw new IllegalArgumentException("Missing required property: " + key);
        }
        return object.get(key).getAsString();
    }

    private int requiredInt(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
            throw new IllegalArgumentException("Missing required property: " + key);
        }
        return object.get(key).getAsInt();
    }

    private int optionalInt(JsonObject object, String key, int defaultValue) {
        return object != null && object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsInt()
                : defaultValue;
    }

    private String optionalString(JsonObject object, String key, String defaultValue) {
        return object != null && object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsString()
                : defaultValue;
    }

    private String safeIdentifier(String value, String label) {
        if (value == null || value.length() > 63 || !SAFE_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    label + " must contain at most 63 letters, numbers, or underscores "
                            + "and start with a letter or underscore");
        }
        return value;
    }

    private String safeMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.isBlank()
                ? error.getClass().getSimpleName()
                : message;
    }

    public interface Operations {
        JsonObject foundryEvent(ServiceCall parentCall, String type, JsonObject params) throws Exception;

        JsonObject foundryQuery(ServiceCall parentCall, String type, JsonObject params) throws Exception;

        JsonObject validateModel(ServiceCall parentCall, JsonObject params) throws Exception;

        JsonObject createModel(ServiceCall parentCall, JsonObject params) throws Exception;

        JsonObject createOrchestration(ServiceCall parentCall, JsonObject params) throws Exception;
    }
}
