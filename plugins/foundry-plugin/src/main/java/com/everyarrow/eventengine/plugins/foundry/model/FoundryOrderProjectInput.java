package com.everyarrow.eventengine.plugins.foundry.model;

import com.everyarrow.eventengine.plugins.foundry.domain.FoundrySqlFunctionGenerator;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Validated technical projection of a saved EveryArrow Order.
 *
 * <p>The public Order remains the commercial record. This value contains only
 * the model and generation selections Foundry is allowed to consume.</p>
 */
public record FoundryOrderProjectInput(
        String submissionId,
        String customerId,
        String packageSha256,
        String ddlText,
        String dialect,
        JsonArray selectedTables,
        JsonObject tableFunctions,
        JsonArray pipelineDefinitions,
        JsonObject deploymentSelection) {

    public static FoundryOrderProjectInput from(JsonObject fulfillmentPackage) {
        String submissionId = requiredString(fulfillmentPackage, "submission_id");
        String customerId = requiredString(fulfillmentPackage, "customer_id");
        requireUuid(submissionId, "submission_id");
        requireUuid(customerId, "customer_id");

        String packageSha256 = requiredString(fulfillmentPackage, "submission_package_sha256");
        JsonObject originalInput = requiredObject(fulfillmentPackage, "original_model_input");
        String format = requiredString(originalInput, "format").trim().toLowerCase(Locale.ROOT);
        if (!"sql".equals(format) && !"ddl".equals(format)) {
            throw new IllegalArgumentException(
                    "This Order requires model design before Foundry generation; its original model is not SQL or DDL.");
        }
        String ddlText = requiredString(originalInput, "content");
        String dialect = optionalString(originalInput, "dialect");
        if (dialect == null) {
            dialect = "postgresql";
        }

        JsonArray serviceSelections = requiredArray(fulfillmentPackage, "service_selections");
        JsonArray selectedTables = new JsonArray();
        JsonObject tableFunctions = new JsonObject();
        Set<String> tableNames = new HashSet<>();

        for (JsonElement selectionElement : serviceSelections) {
            if (!selectionElement.isJsonObject()) {
                throw new IllegalArgumentException("Every service selection must be an object.");
            }
            JsonObject selection = selectionElement.getAsJsonObject();
            String resource = requiredString(selection, "resource");
            String tableName = unqualifiedTableName(resource);
            if (!tableNames.add(tableName)) {
                throw new IllegalArgumentException(
                        "The Order selects the same materialized table more than once: " + tableName);
            }

            JsonArray operations = requiredArray(selection, "operations");
            JsonArray validatedOperations = new JsonArray();
            Set<String> uniqueOperations = new HashSet<>();
            for (JsonElement operationElement : operations) {
                String operation = operationElement.getAsString().trim().toLowerCase(Locale.ROOT);
                if (!FoundrySqlFunctionGenerator.supportedFunctions().contains(operation)) {
                    throw new IllegalArgumentException("Unsupported Foundry function type: " + operation);
                }
                if (uniqueOperations.add(operation)) {
                    validatedOperations.add(operation);
                }
            }
            selectedTables.add(tableName);
            tableFunctions.add(tableName, validatedOperations);
        }
        if (selectedTables.isEmpty()) {
            throw new IllegalArgumentException("The Order does not select any tables for Foundry generation.");
        }

        JsonArray pipelines = requiredArray(fulfillmentPackage, "pipeline_candidates").deepCopy();
        JsonObject selections = requiredObject(fulfillmentPackage, "selections").deepCopy();
        JsonObject deployment = new JsonObject();
        deployment.addProperty(
                "included",
                selections.has("deployment")
                        && !selections.get("deployment").isJsonNull()
                        && selections.get("deployment").getAsBoolean());

        return new FoundryOrderProjectInput(
                submissionId,
                customerId,
                packageSha256,
                ddlText,
                dialect,
                selectedTables,
                tableFunctions,
                pipelines,
                deployment);
    }

    public JsonObject toProjectParams(String modelId, String projectName) {
        JsonObject params = new JsonObject();
        params.addProperty("customer_id", customerId);
        params.addProperty("project_name", projectName);
        params.addProperty("model_id", modelId);
        params.add("selected_tables", selectedTables.deepCopy());
        params.add("table_functions", tableFunctions.deepCopy());
        params.addProperty("source_submission_id", submissionId);
        params.addProperty("source_package_sha256", packageSha256);
        params.add("pipeline_definitions", pipelineDefinitions.deepCopy());
        params.add("deployment_selection", deploymentSelection.deepCopy());
        return params;
    }

    private static String unqualifiedTableName(String resource) {
        String normalized = resource.trim();
        int separator = normalized.lastIndexOf('.');
        String tableName = separator >= 0 ? normalized.substring(separator + 1) : normalized;
        FoundrySqlFunctionGenerator.validateIdentifier(tableName, "table");
        return tableName;
    }

    private static void requireUuid(String value, String key) {
        try {
            UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(key + " must be a UUID.", invalid);
        }
    }

    private static String requiredString(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()
                || value.getAsString().isBlank()) {
            throw new IllegalArgumentException(key + " is required.");
        }
        return value.getAsString();
    }

    private static String optionalString(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        String text = value.getAsString().trim();
        return text.isEmpty() ? null : text;
    }

    private static JsonObject requiredObject(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException(key + " is required.");
        }
        return value.getAsJsonObject();
    }

    private static JsonArray requiredArray(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || !value.isJsonArray()) {
            throw new IllegalArgumentException(key + " is required.");
        }
        return value.getAsJsonArray();
    }
}
