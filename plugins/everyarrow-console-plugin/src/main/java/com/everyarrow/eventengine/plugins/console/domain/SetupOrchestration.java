package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.utility.metadata.PipelineMetadataUtils;
import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.console.EveryArrowConsolePlugin;
import com.everyarrow.eventengine.plugins.console.model.PerchHelper;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.json.JsonUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.everyarrow.dittoe.schema.BehaviorType;
import org.everyarrow.dittoe.schema.Field;
import org.everyarrow.dittoe.schema.Resource;
import org.everyarrow.dittoe.schema.SourceToTargetMapping;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.everyarrow.utilities.json.JsonUtils.existsAndNotNull;
import static com.everyarrow.dittoe.io.database.servers.mssql.writer.strategy.MergeStrategy.MERGE_MATCH_COLUMNS;
import static com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.UpsertOnConflictStrategy.UPSERT_CONFLICT_CONSTRAINT;

public class SetupOrchestration {
    private static final Logger logger = LoggerFactory.getLogger(SetupOrchestration.class);
    private final PostgresHelper postgresHelper;
    private final WizardDraftPreparationService wizardDraftPreparationService;
    private final Engine engine;
    private static final int TOTAL_STEPS = 37;
    private static final String POSTGRES_UPSERT_STRATEGY =
            "com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.UpsertOnConflictStrategy";
    private static final String JDBC_INSERT_STRATEGY =
            "com.everyarrow.dittoe.io.database.servers.jdbc.writer.strategy.InsertStrategy";
    private int currentStep = 0;
    private boolean versionedDraft;
    private String requestId = null;
    private String operationCustomer;
    private boolean committed;
    private int versionedTotal = 3;
    private final WizardOperationRepository operations = new WizardOperationRepository();
    private static final ExecutorService executorService = Executors.newCachedThreadPool();

    public SetupOrchestration(Engine engine) {
        this(engine, new PostgresHelper(engine), new WizardDraftPreparationService());
    }

    SetupOrchestration(
            Engine engine,
            PostgresHelper postgresHelper,
            WizardDraftPreparationService wizardDraftPreparationService) {
        this.engine = engine;
        this.postgresHelper = postgresHelper;
        this.wizardDraftPreparationService = wizardDraftPreparationService;
    }

    public String createPipelineMetadataGroup(ServiceCall serviceCall) throws Exception {
        validateExclusiveInput(serviceCall);
        JsonObject params = serviceCall.getParams();
        params.remove("_wizard_operation_id");
        this.requestId = params.has("save_request_id")
                ? UUID.fromString(params.get("save_request_id").getAsString()).toString()
                : UUID.randomUUID().toString();
        if (params.has("wizard_draft")) {
            operationCustomer = params.get("customer_id").getAsString();
            JsonObject input = new JsonObject();
            input.add("wizard_draft", params.get("wizard_draft").deepCopy());
            input.addProperty("is_created_by_system", params.has("is_created_by_system")
                    && params.get("is_created_by_system").getAsBoolean());
            versionedTotal = params.getAsJsonObject("wizard_draft").getAsJsonArray("pipelines").size() + 2;
            if (versionedTotal < 3 || versionedTotal > 1002) throw new IllegalArgumentException("Expected 1 to 1000 pipelines");
            if (!operations.begin(operationCustomer, requestId, "SAVE", input, versionedTotal)) {
                return "{\"success\":true,\"requestId\":\"%s\"}".formatted(requestId);
            }
            params.addProperty("_wizard_operation_id", requestId);
        }
        this.currentStep = 0;
        registerSetupRequest(serviceCall);

        final ClassLoader pluginCL = SetupOrchestration.class.getClassLoader();
        CompletableFuture.runAsync(() -> {
            Thread.currentThread().setContextClassLoader(pluginCL);
            try {
                processCreatePipelineMetadataGroup(serviceCall);
            } catch (Exception e) {
                logger.error("[SetupOrchestration] Error in async orchestration for requestId {}", requestId, e);
                emitCompletionError(e);
            }
        }, executorService);

        return "{\"success\": %s, \"requestId\": \"%s\"}".formatted(true, requestId);
    }

    public JsonObject createPipelineMetadataGroupSync(ServiceCall serviceCall) throws Exception {
        validateExclusiveInput(serviceCall);
        serviceCall.getParams().remove("_wizard_operation_id");
        this.requestId = UUID.randomUUID().toString();
        this.currentStep = 0;
        registerSetupRequest(serviceCall);
        return processCreatePipelineMetadataGroup(serviceCall);
    }

    private JsonObject processCreatePipelineMetadataGroup(ServiceCall serviceCall) throws Exception {
        versionedDraft = serviceCall.getParams().has("wizard_draft");
        try {
            emitStep("Starting pipeline metadata group creation");

            emitStep("Populating resources fields, merge properties, and adding dependencies");
            prepareForPersistence(serviceCall);
            if (operationCustomer == null) completePhase();
            emitStep("Populated resources fields, merge properties, and adding dependencies");

            emitStep("Creating perch group and jobs");
            this.createPerchGroupAndJobs(serviceCall);
            completePhase();
            emitStep("Created perch group and jobs");

            emitStep("Saving orchestration");
            JsonObject response = persistPreparedGroup(serviceCall);
            if (response.has("error") && !response.get("error").isJsonNull()) {
                throw new RuntimeException(response.get("error").getAsString());
            }

            String pipelineMetadataGroupId = null;
            if (response.has("id") && !response.get("id").isJsonNull()) {
                pipelineMetadataGroupId = response.get("id").getAsString();
            } else if (response.has("data") && response.get("data").isJsonObject()
                    && response.getAsJsonObject("data").has("id")
                    && !response.getAsJsonObject("data").get("id").isJsonNull()) {
                pipelineMetadataGroupId = response.getAsJsonObject("data").get("id").getAsString();
            }

            if (pipelineMetadataGroupId == null || pipelineMetadataGroupId.isBlank()) {
                throw new RuntimeException("create_pipeline_metadata_group returned no group ID. Response: " + response);
            }
            committed = true;
            completePhase();
            emitStep("Saved orchestration");

            emitCompletion("Pipeline metadata group created successfully", pipelineMetadataGroupId);
            JsonObject result = new JsonObject();
            result.addProperty("success", true);
            result.addProperty("request_id", requestId);
            result.addProperty("pipeline_metadata_group_id", pipelineMetadataGroupId);
            if (serviceCall.getParams().has("dependencies")) {
                result.add("dependencies", serviceCall.getParams().get("dependencies").deepCopy());
            }
            if (serviceCall.getParams().has("execution_order")) {
                result.add("execution_order", serviceCall.getParams().get("execution_order").deepCopy());
            }
            return result;
        } catch (Exception e) {
            logger.error("[SetupOrchestration] Error in processCreatePipelineMetadataGroup for requestId {}", requestId, e);
            emitCompletionError(e);
            throw e;
        }
    }

    void prepareForPersistence(ServiceCall serviceCall) throws Exception {
        validateExclusiveInput(serviceCall);
        JsonObject params = serviceCall.getParams();
        if (params != null && params.has("wizard_draft")) {
            if (params.get("wizard_draft") == null || !params.get("wizard_draft").isJsonObject()) {
                throw new DittoeDiscoveryException(
                        "DRAFT_CONTRACT_UNSUPPORTED", "wizard_draft must be a contract-versioned object.");
            }
            if (!existsAndNotNull(params, "customer_id")) {
                throw new DittoeDiscoveryException(
                        "UNAUTHORIZED_CONNECTION", "Authenticated customer scope is required.");
            }
            WizardDraftPreparationService.PreparationResult result = operationCustomer == null
                    ? wizardDraftPreparationService.prepare(
                    params.getAsJsonObject("wizard_draft"),
                    params.get("customer_id").getAsString())
                    : wizardDraftPreparationService.prepare(params.getAsJsonObject("wizard_draft"), operationCustomer,
                            this::recordPreparedPipeline);
            result.applyTo(params);
            return;
        }
        prepareOrchestrationToSave(serviceCall);
    }

    JsonObject persistPreparedGroup(ServiceCall serviceCall) throws Exception {
        return getPostgresHelper().createPipelineMetadataGroupRecord(serviceCall);
    }

    static void validateExclusiveInput(ServiceCall serviceCall) {
        JsonObject params = serviceCall == null ? null : serviceCall.getParams();
        boolean hasLegacy = params != null && params.has("pipeline_metadata_list");
        boolean hasDraft = params != null && params.has("wizard_draft");
        if (hasLegacy && hasDraft) {
            throw new DittoeDiscoveryException(
                    "DRAFT_CONTRACT_UNSUPPORTED",
                    "Provide either pipeline_metadata_list or wizard_draft, not both.");
        }
    }

    private List<String> getPipelineNames(ServiceCall serviceCall) {
        JsonObject params = serviceCall.getParams();
        List<String> pipelineNames = new ArrayList<>();

        if (existsAndNotNull(params, "pipeline_metadata_list")) {
            for (JsonElement pipelineMetadataElement : params.get("pipeline_metadata_list").getAsJsonArray()) {
                pipelineNames.add(pipelineMetadataElement.getAsJsonObject().get("shortName").getAsString());
            }
        }

        return pipelineNames;
    }

    /**
     * Creates Perch group and jobs via the newer idempotent create/get APIs.
     */
    private void createPerchGroupAndJobs(ServiceCall serviceCall) throws Exception {
        JsonObject params = serviceCall.getParams();
        String customerId = params.get("customer_id").getAsString();

        String systemName = "EveryArrow";
        String applicationName = "DITTOE Swarm";
        String groupName = params.get("name").getAsString();
        String environment = params.get("perch_environment").getAsString();

        PerchHelper perchHelper = new PerchHelper();

        emitStep("Calling Perch API to create group");
        JsonObject createGroupParams = new JsonObject();
        createGroupParams.addProperty("name", groupName);
        createGroupParams.addProperty("customer_id", customerId);
        createGroupParams.addProperty("application_name", applicationName);
        createGroupParams.addProperty("system_name", systemName);
        createGroupParams.addProperty("description", params.has("description") && !params.get("description").isJsonNull()
                ? params.get("description").getAsString()
                : null);
        createGroupParams.addProperty("environment", environment);
        createGroupParams.addProperty("enabled", true);
        if (params.has("_api_key")) {
            createGroupParams.add("_api_key", params.get("_api_key"));
        }

        JsonObject groupResult = perchHelper.executeObject(serviceCall, "create_group", createGroupParams);
        logger.info("[SetupOrchestration] create_group result: {}", groupResult);

        String groupId = extractPerchId(groupResult, "groupId", "group_id");
        if (groupId == null) {
            throw new RuntimeException("create_group returned no group ID. Response: " + groupResult);
        }

        Map<String, String> pipelineNameToPerchJobIdMap = new HashMap<>();
        emitStep("Calling Perch API to create jobs");
        for (String jobName : getPipelineNames(serviceCall)) {
            JsonObject createJobParams = new JsonObject();
            createJobParams.addProperty("name", jobName);
            createJobParams.addProperty("group_id", groupId);
            createJobParams.addProperty("customer_id", customerId);
            createJobParams.addProperty("application_name", applicationName);
            createJobParams.addProperty("system_name", systemName);
            createJobParams.addProperty("description", params.has("description") && !params.get("description").isJsonNull()
                    ? params.get("description").getAsString()
                    : null);
            createJobParams.addProperty("environment", environment);
            createJobParams.addProperty("enabled", true);
            if (params.has("_api_key")) {
                createJobParams.add("_api_key", params.get("_api_key"));
            }

            JsonObject jobResult = perchHelper.executeObject(serviceCall, "create_job", createJobParams);
            logger.info("[SetupOrchestration] create_job result for {}: {}", jobName, jobResult);
            String jobId = extractPerchId(jobResult, "jobId", "job_id");
            if (jobId == null) {
                throw new RuntimeException("create_job returned no job ID for '" + jobName + "'. Response: " + jobResult);
            }
            pipelineNameToPerchJobIdMap.put(jobName, jobId);
        }
        emitStep("Perch API calls completed successfully");

        params.addProperty("instrument_unit_id", groupId);

        if (existsAndNotNull(params, "pipeline_metadata_list")) {
            emitStep("Updating pipeline metadata with job IDs");
            for (JsonElement pipelineMetadataElement : params.get("pipeline_metadata_list").getAsJsonArray()) {
                JsonObject pipelineMetadataJson = pipelineMetadataElement.getAsJsonObject();
                pipelineMetadataJson.get("behaviors").getAsJsonArray().forEach(behaviorElement -> {
                    JsonObject behaviorJson = behaviorElement.getAsJsonObject();
                    if (behaviorJson.get("behaviorType").getAsString().equals(BehaviorType.Instrumentation.name())) {
                        JsonObject properties = behaviorJson.get("properties").getAsJsonObject();
                        properties.addProperty("jobId",
                                pipelineNameToPerchJobIdMap.get(pipelineMetadataJson.get("shortName").getAsString()));
                        properties.addProperty("customerId", customerId);
                    }
                });
            }
            emitStep("Pipeline metadata updated with job IDs");
        }
    }

    private String extractPerchId(JsonObject result, String camelKey, String snakeKey) {
        if (result == null) {
            return null;
        }
        if (result.has(camelKey) && !result.get(camelKey).isJsonNull()) {
            return result.get(camelKey).getAsString();
        }
        if (result.has(snakeKey) && !result.get(snakeKey).isJsonNull()) {
            return result.get(snakeKey).getAsString();
        }
        if (result.has("data") && result.get("data").isJsonObject()) {
            JsonObject data = result.getAsJsonObject("data");
            if (data.has(camelKey) && !data.get(camelKey).isJsonNull()) {
                return data.get(camelKey).getAsString();
            }
            if (data.has(snakeKey) && !data.get(snakeKey).isJsonNull()) {
                return data.get(snakeKey).getAsString();
            }
        }
        return null;
    }

    private boolean isSyntheticFileTarget(JsonObject serverJson) {
        if (!existsAndNotNull(serverJson, "type") || !existsAndNotNull(serverJson, "connectionDetails")) {
            return false;
        }

        String serverType = serverJson.get("type").getAsString();
        JsonObject connectionDetails = serverJson.getAsJsonObject("connectionDetails");
        String detailKey = serverType.toLowerCase() + "Type";
        if (!existsAndNotNull(connectionDetails, detailKey)) {
            return false;
        }

        String concreteType = connectionDetails.get(detailKey).getAsString().toLowerCase();
        return concreteType.equals("sftpserver")
                || concreteType.equals("ftpserver")
                || concreteType.equals("localfileserver");
    }

    private void prepareOrchestrationToSave(ServiceCall serviceCall) throws Exception {
        JsonObject params = serviceCall.getParams();

        if (existsAndNotNull(params, "pipeline_metadata_list")) {
            emitStep("Retrieving server default strategies");
            int sourceServerId = params.get("source_server_id").getAsInt();
            int targetServerId = params.get("target_server_id").getAsInt();
            JsonObject sourceServerDefaultStrategy = this.getPostgresHelper()
                    .getDefaultStrategyForCustomerServer(sourceServerId, true);
            JsonObject targetServerDefaultStrategy = this.getPostgresHelper()
                    .getDefaultStrategyForCustomerServer(targetServerId, false);
            emitStep("Server default strategies retrieved");

            Map<String, Resource> nameToSourceResourceMap = new HashMap<>();
            Map<String, Resource> nameToTargetResourceMap = new HashMap<>();
            Map<String, String> targetResourceNameToPipelineName = new HashMap<>();
            Map<String, String> sourceResourceNameToTargetResourceName = new HashMap<>();
            Map<String, List<String>> sourceResourceDependenciesMap = new HashMap<>();
            Map<String, Map<String, String>> sourceResourcePropertiesForMergeMap = new HashMap<>();
            Map<String, List<String>> targetResourceDependenciesMap;

            emitStep("Processing pipeline metadata list and extracting resources");
            JsonArray pipelineMetadataList = params.get("pipeline_metadata_list").getAsJsonArray();
            if (pipelineMetadataList.isEmpty()) {
                throw new IllegalStateException(
                        "No pipelines were generated for this orchestration. Check the selected source/target resources and try again.");
            }
            for (JsonElement pipelineMetadataElement : pipelineMetadataList) {
                JsonObject pipelineMetadataJson = pipelineMetadataElement.getAsJsonObject();

                JsonObject sourceResourceJson = pipelineMetadataJson.get("sourceResourceToProcess").getAsJsonObject();
                if (!existsAndNotNull(sourceResourceJson, "strategy")) {
                    sourceResourceJson.addProperty("strategy", sourceServerDefaultStrategy.get("path").getAsString());
                }
                String sourceResourceName = sourceResourceJson.get("resourceName").getAsString();
                Resource sourceResource = PipelineMetadataUtils.deserializeResource(sourceResourceJson, true);
                nameToSourceResourceMap.put(sourceResourceName, sourceResource);

                JsonObject targetResourceJson = pipelineMetadataJson.get("targetResourceToProcess").getAsJsonObject();
                targetResourceJson.addProperty("strategy", targetServerDefaultStrategy.get("path").getAsString());
                String targetResourceName = targetResourceJson.get("resourceName").getAsString();
                Resource targetResource = PipelineMetadataUtils.deserializeResource(targetResourceJson, false);
                nameToTargetResourceMap.put(targetResourceName, targetResource);
                sourceResourceNameToTargetResourceName.put(sourceResourceName, targetResourceName);

                String pipelineName = pipelineMetadataJson.get("shortName").getAsString();
                targetResourceNameToPipelineName.put(targetResourceName, pipelineName);
            }
            emitStep("Pipeline metadata processing completed");

            emitStep("Initializing source server connection");
            JsonObject sourceServerJson = pipelineMetadataList.get(0).getAsJsonObject().get("sourceResourceToProcess")
                    .getAsJsonObject().get("server").getAsJsonObject();
            Resource representativeSourceResource = nameToSourceResourceMap.values().stream()
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No source resources found for orchestration."));
            try (IOServer sourceServer = PipelineMetadataUtils.deserializeServer(sourceServerJson, representativeSourceResource, true)) {
                sourceServer.init();
                emitStep("Source server connection established");

                List<Resource> sourceResources = nameToSourceResourceMap.values().stream().toList();
                emitStep("Getting source resources fields");
                Map<String, List<Field>> sourceResourcesFields = sourceServer.getResourcesFields(sourceResources);
                emitStep("Retrieved source resources fields");

                if (isSyntheticDatabaseTarget(params.get("target_server_id").getAsInt(), pipelineMetadataList)) {
                    emitStep("Getting source resource dependencies for mirrored database target");
                    sourceResourceDependenciesMap = sourceServer.getResourcesDependencies(sourceResources);
                    emitStep("Retrieved source resource dependencies for mirrored database target");

                    emitStep("Getting source merge properties for mirrored database target");
                    sourceResourcePropertiesForMergeMap = sourceServer.getPropertiesForMerge(sourceResources);
                    emitStep("Retrieved source merge properties for mirrored database target");
                }

                emitStep("Processing source resource fields");
            for (Map.Entry<String, Resource> entry : nameToSourceResourceMap.entrySet()) {
                if (!sourceResourcesFields.containsKey(entry.getKey())) {
                    throw new Exception("Source resource fields " + entry.getKey() + " not found");
                }
                    List<Field> resourceFields = sourceResourcesFields.get(entry.getKey());
                entry.getValue().setFields(resourceFields);
            }
            emitStep("Source resource fields processing completed");

            emitStep("Hydrating target resources with source fields when target fields are not yet discoverable");
            for (JsonElement pipelineMetadataElement : pipelineMetadataList) {
                JsonObject pipelineMetadataJson = pipelineMetadataElement.getAsJsonObject();

                String sourceResourceName = pipelineMetadataJson.get("sourceResourceToProcess")
                        .getAsJsonObject()
                        .get("resourceName")
                        .getAsString();
                String targetResourceName = pipelineMetadataJson.get("targetResourceToProcess")
                        .getAsJsonObject()
                        .get("resourceName")
                        .getAsString();

                Resource sourceResource = nameToSourceResourceMap.get(sourceResourceName);
                Resource targetResource = nameToTargetResourceMap.get(targetResourceName);
                if (sourceResource == null || targetResource == null) {
                    continue;
                }

                if (targetResource.getFields() == null || targetResource.getFields().isEmpty()) {
                    targetResource.setFields(sourceResource.getFields());
                }
            }
            emitStep("Target resource hydration completed");
            }

            emitStep("Initializing target server connection");
            JsonObject targetServerJson = pipelineMetadataList.get(0).getAsJsonObject().get("targetResourceToProcess")
                    .getAsJsonObject().get("server").getAsJsonObject();
            Resource representativeTargetResource = nameToTargetResourceMap.values().stream()
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No target resources found for orchestration."));
            try (IOServer targetServer = PipelineMetadataUtils.deserializeServer(targetServerJson, representativeTargetResource, false)) {
                targetServer.init();
                emitStep("Target server connection established");

                List<Resource> targetResources = nameToTargetResourceMap.values().stream().toList();
                Map<String, List<Field>> targetResourcesFields = new HashMap<>();
                Map<String, Map<String, String>> targetResourcePropertiesForMerge = new HashMap<>();
                targetResourceDependenciesMap = new HashMap<>();

                if (!isSyntheticFileTarget(targetServerJson)) {
                    emitStep("Getting target resources fields");
                    targetResourcesFields = targetServer.getResourcesFields(targetResources);
                    emitStep("Retrieved target resources fields");

                    emitStep("Getting target resources properties for merge");
                    targetResourcePropertiesForMerge = targetServer.getPropertiesForMerge(targetResources);
                    emitStep("Retrieved target resources properties for merge");
                    logger.debug("Target resource properties for merge: {}", targetResourcePropertiesForMerge);

                    emitStep("Getting target resources dependencies");
                    targetResourceDependenciesMap = targetServer.getResourcesDependencies(targetResources);
                    emitStep("Retrieved target resources dependencies");
                    logger.debug("Target resource dependencies: {}", targetResourceDependenciesMap);
                }

                emitStep("Processing target resource fields and properties");
                for (Map.Entry<String, Resource> entry : nameToTargetResourceMap.entrySet()) {
                    List<Field> resourceFields = targetResourcesFields.get(entry.getKey());
                    if (resourceFields == null || resourceFields.isEmpty()) {
                        resourceFields = entry.getValue().getFields();
                    }
                    if (resourceFields == null || resourceFields.isEmpty()) {
                        throw new Exception("Target resource " + entry.getKey() + " fields not found");
                    }
                    entry.getValue().setFields(resourceFields);

                    Map<String, String> resourcePropertiesForMerge = targetResourcePropertiesForMerge
                            .getOrDefault(entry.getKey(), new HashMap<>());
                    if ((resourcePropertiesForMerge == null || resourcePropertiesForMerge.isEmpty())
                            && !sourceResourcePropertiesForMergeMap.isEmpty()) {
                        String sourceResourceName = sourceResourceNameToTargetResourceName.entrySet().stream()
                                .filter(mapping -> entry.getKey().equals(mapping.getValue()))
                                .map(Map.Entry::getKey)
                                .findFirst()
                                .orElse(null);

                        if (sourceResourceName != null) {
                            resourcePropertiesForMerge = sourceResourcePropertiesForMergeMap
                                    .getOrDefault(sourceResourceName, new HashMap<>());
                        }
                    }
                    if (POSTGRES_UPSERT_STRATEGY.equals(entry.getValue().getStrategy())
                            && !resourcePropertiesForMerge.containsKey(UPSERT_CONFLICT_CONSTRAINT)) {
                        String mergeMatchColumns = resourcePropertiesForMerge.get(MERGE_MATCH_COLUMNS);
                        if ((mergeMatchColumns == null || mergeMatchColumns.isBlank())
                                && sourceResourcePropertiesForMergeMap != null
                                && !sourceResourcePropertiesForMergeMap.isEmpty()) {
                            String sourceResourceName = sourceResourceNameToTargetResourceName.entrySet().stream()
                                    .filter(mapping -> entry.getKey().equals(mapping.getValue()))
                                    .map(Map.Entry::getKey)
                                    .findFirst()
                                    .orElse(null);
                            if (sourceResourceName != null) {
                                Map<String, String> sourceMergeProperties = sourceResourcePropertiesForMergeMap
                                        .getOrDefault(sourceResourceName, new HashMap<>());
                                mergeMatchColumns = sourceMergeProperties.get(MERGE_MATCH_COLUMNS);
                                if (mergeMatchColumns != null && !mergeMatchColumns.isBlank()) {
                                    resourcePropertiesForMerge.put(MERGE_MATCH_COLUMNS, mergeMatchColumns);
                                }
                            }
                        }
                        if (mergeMatchColumns != null && !mergeMatchColumns.isBlank()) {
                            resourcePropertiesForMerge.put(UPSERT_CONFLICT_CONSTRAINT,
                                    entry.getValue().getResourceName() + "_pkey");
                        }
                        ensureCompatiblePostgresWriteStrategy(
                                entry.getValue(), resourcePropertiesForMerge, mergeMatchColumns);
                    }
                    entry.getValue().getResourceProperties().putAll(resourcePropertiesForMerge);
                }
                emitStep("Target resource processing completed");
            }

            emitStep("Creating source-to-target mappings");
            for (JsonElement pipelineMetadataElement : pipelineMetadataList) {
                JsonObject pipelineMetadataJson = pipelineMetadataElement.getAsJsonObject();

                JsonObject sourceResourceJson = pipelineMetadataJson.get("sourceResourceToProcess").getAsJsonObject();
                String sourceResourceName = sourceResourceJson.get("resourceName").getAsString();
                Resource sourceResource = nameToSourceResourceMap.get(sourceResourceName);

                JsonObject targetResourceJson = pipelineMetadataJson.get("targetResourceToProcess").getAsJsonObject();
                String targetResourceName = targetResourceJson.get("resourceName").getAsString();
                Resource targetResource = nameToTargetResourceMap.get(targetResourceName);

                pipelineMetadataJson.add("sourceResourceToProcess",
                        PipelineMetadataUtils.serializeResource(sourceResource, true));
                pipelineMetadataJson.add("targetResourceToProcess",
                        PipelineMetadataUtils.serializeResource(targetResource, false));

                Map<String, Field> targetResourceFieldNameToFieldMap = new HashMap<>();
                Map<String, Field> targetResourceFieldSanitizedNameToFieldMap = new HashMap<>();
                for (Field targetResourceField : targetResource.getFields()) {
                    targetResourceFieldNameToFieldMap.put(targetResourceField.getName().toLowerCase(),
                            targetResourceField);
                    targetResourceFieldSanitizedNameToFieldMap.put(
                            targetResourceField.getName().toLowerCase().replaceAll("[\\s_\\-]", ""),
                            targetResourceField);
                }

                List<SourceToTargetMapping> sourceToTargetMappings = new ArrayList<>();
                for (Field sourceResourceField : sourceResource.getFields()) {
                    Field matchingTargetField = targetResourceFieldNameToFieldMap
                            .get(sourceResourceField.getName().toLowerCase());

                    if (matchingTargetField == null) {
                        String sanitizedSourceName = sourceResourceField.getName().toLowerCase().replaceAll("[\\s_\\-]", "");
                        matchingTargetField = targetResourceFieldSanitizedNameToFieldMap.get(sanitizedSourceName);
                        if (matchingTargetField != null) {
                            logger.info("Matched source field '{}' to target field '{}' using sanitized name match",
                                    sourceResourceField.getName(), matchingTargetField.getName());
                        }
                    }

                    if (matchingTargetField == null) {
                        String sanitizedSourceName = sourceResourceField.getName().toLowerCase().replaceAll("[\\s_\\-]", "");
                        for (Map.Entry<String, Field> entry2 : targetResourceFieldSanitizedNameToFieldMap.entrySet()) {
                            if (sanitizedSourceName.startsWith(entry2.getKey())
                                    || entry2.getKey().startsWith(sanitizedSourceName)) {
                                matchingTargetField = entry2.getValue();
                                logger.info("Matched source field '{}' to target field '{}' using prefix match",
                                        sourceResourceField.getName(), matchingTargetField.getName());
                                break;
                            }
                        }
                    }

                    if (matchingTargetField != null) {
                        sourceToTargetMappings.add(new SourceToTargetMapping(sourceResourceField, matchingTargetField));
                    } else {
                        logger.warn("No matching target field found for source field '{}' in pipeline '{}'",
                                sourceResourceField.getName(), pipelineMetadataJson.get("shortName").getAsString());
                    }
                }
                pipelineMetadataJson.add("S2TMap", PipelineMetadataUtils.serializeS2TMap(sourceToTargetMappings));
            }
            emitStep("Source-to-target mappings created");

            emitStep("Processing pipeline dependencies");
            if (!hasAnyDependencyEdges(targetResourceDependenciesMap)
                    && hasAnyDependencyEdges(sourceResourceDependenciesMap)) {
                for (Map.Entry<String, List<String>> entry : sourceResourceDependenciesMap.entrySet()) {
                    String targetResourceName = sourceResourceNameToTargetResourceName.get(entry.getKey());
                    if (targetResourceName == null) {
                        continue;
                    }

                    List<String> translatedDependencies = entry.getValue().stream()
                            .map(sourceResourceNameToTargetResourceName::get)
                            .filter(java.util.Objects::nonNull)
                            .toList();
                    targetResourceDependenciesMap.put(targetResourceName, translatedDependencies);
                }
            }

            Map<String, List<String>> pipelineDependencies = new HashMap<>();
            for (Map.Entry<String, List<String>> entry : targetResourceDependenciesMap.entrySet()) {
                String targetResourceName = entry.getKey();
                List<String> targetResourceDependencies = entry.getValue();
                String pipelineName = targetResourceNameToPipelineName.get(targetResourceName);
                if (pipelineName == null) {
                    continue;
                }
                List<String> dependentPipelineName = targetResourceDependencies.stream()
                        .map(targetResourceNameToPipelineName::get)
                        .filter(java.util.Objects::nonNull)
                        .toList();
                pipelineDependencies.put(pipelineName, dependentPipelineName);
            }

            PipelineDependencyGraph.Plan dependencyPlan =
                    PipelineDependencyGraph.plan(pipelineMetadataList, pipelineDependencies);
            params.add("dependencies", JsonUtils.getGson().toJsonTree(dependencyPlan.dependencies()));
            params.add("execution_order", JsonUtils.getGson().toJsonTree(dependencyPlan.executionOrder()));
            params.add("pipeline_metadata_list", dependencyPlan.orderedPipelines());
            int sourceSupportedServerId =
                    sourceServerDefaultStrategy.get("supported_server_id").getAsInt();
            int targetSupportedServerId =
                    targetServerDefaultStrategy.get("supported_server_id").getAsInt();
            for (JsonElement pipelineElement : dependencyPlan.orderedPipelines()) {
                PostgresHelper.protectPipelineMetadata(
                        pipelineElement.getAsJsonObject(),
                        sourceSupportedServerId,
                        targetSupportedServerId,
                        true);
            }
            emitStep("Pipeline dependencies processing completed");
        }
    }

    static void ensureCompatiblePostgresWriteStrategy(Resource resource,
                                                      Map<String, String> mergeProperties,
                                                      String mergeMatchColumns) {
        if (!POSTGRES_UPSERT_STRATEGY.equals(resource.getStrategy())
                || mergeProperties.containsKey(UPSERT_CONFLICT_CONSTRAINT)) {
            return;
        }

        if (mergeMatchColumns != null && !mergeMatchColumns.isBlank()) {
            mergeProperties.put(UPSERT_CONFLICT_CONSTRAINT, resource.getResourceName() + "_pkey");
            return;
        }

        logger.warn("Target resource {} has no merge key; using insert strategy instead of PostgreSQL upsert",
                resource.getResourceName());
        resource.setStrategy(JDBC_INSERT_STRATEGY);
    }

    private JsonObject engineExecute(String serviceType, JsonObject params) throws Exception {
        ServiceCall call = new ServiceCall(engine);
        call.setType(serviceType);
        call.setParams(params != null ? params : new JsonObject());
        ServiceCallResponse response = engine.execute(call);
        return response.getBodyAsObject() != null ? response.getBodyAsObject() : new JsonObject();
    }

    private boolean isSyntheticDatabaseTarget(int targetServerId, JsonArray pipelineMetadataList) {
        if (pipelineMetadataList == null || pipelineMetadataList.isEmpty()) {
            return false;
        }

        JsonObject targetServerJson = pipelineMetadataList.get(0)
                .getAsJsonObject()
                .get("targetResourceToProcess")
                .getAsJsonObject()
                .get("server")
                .getAsJsonObject();

        if (!existsAndNotNull(targetServerJson, "type") || !existsAndNotNull(targetServerJson, "connectionDetails")) {
            return false;
        }

        String serverType = targetServerJson.get("type").getAsString();
        if (!"Database".equalsIgnoreCase(serverType)) {
            return false;
        }

        JsonObject connectionDetails = targetServerJson.getAsJsonObject("connectionDetails");
        String detailKey = serverType.toLowerCase() + "Type";
        if (!existsAndNotNull(connectionDetails, detailKey)) {
            return false;
        }

        String concreteType = connectionDetails.get(detailKey).getAsString().toLowerCase();
        return concreteType.equals("mysqlserver")
                || concreteType.equals("postgresqlserver")
                || concreteType.equals("mssqlserver")
                || concreteType.equals("sqliteserver");
    }

    private boolean hasAnyDependencyEdges(Map<String, List<String>> dependenciesMap) {
        if (dependenciesMap == null || dependenciesMap.isEmpty()) {
            return false;
        }

        return dependenciesMap.values().stream()
                .anyMatch(dependencies -> dependencies != null && !dependencies.isEmpty());
    }

    public PostgresHelper getPostgresHelper() {
        return postgresHelper;
    }

    private void emitStep(String stepDescription) {
        if (!versionedDraft) currentStep++;
        SocketIoService socketIoService = EveryArrowConsolePlugin.getSocketIoService();
        if (socketIoService != null && requestId != null) {
            socketIoService.emitSetupOrchestrationUpdate(requestId, stepDescription, currentStep,
                    versionedDraft ? versionedTotal : TOTAL_STEPS);
        } else {
            logger.debug("[SetupOrchestration] Cannot emit step update - socketIoService: {}, requestId: {}",
                    (socketIoService != null ? "available" : "null"), requestId);
        }
    }

    private void completePhase() throws Exception {
        if (versionedDraft) currentStep++;
        if (operationCustomer != null && !committed) operations.progress(operationCustomer, requestId, currentStep);
    }

    private void recordPreparedPipeline(int count) {
        currentStep = count;
        try {
            operations.progress(operationCustomer, requestId, count);
        } catch (Exception error) {
            throw new IllegalStateException("Unable to record save progress", error);
        }
        emitStep("Prepared " + count + " pipelines for saving");
    }

    private void emitCompletion(String message, String pipelineMetadataGroupId) {
        SocketIoService socketIoService = EveryArrowConsolePlugin.getSocketIoService();
        if (socketIoService != null && requestId != null) {
            socketIoService.emitSetupOrchestrationComplete(requestId, true, message, pipelineMetadataGroupId);
        } else {
            logger.debug("[SetupOrchestration] Cannot emit completion - socketIoService: {}, requestId: {}",
                    (socketIoService != null ? "available" : "null"), requestId);
        }
    }

    private void emitCompletionError(Exception exception) {
        if (committed) {
            logger.warn("Save committed; notification failed for {}", requestId, exception);
            return;
        }
        if (operationCustomer != null) {
            try {
                operations.finish(operationCustomer, requestId,
                        WizardOperationRepository.completion(requestId, false, null));
            } catch (Exception persistenceFailure) {
                logger.error("Could not record operation failure for {}", requestId, persistenceFailure);
            }
        }
        String errorCode = exception instanceof DittoeDiscoveryException discoveryError
                ? discoveryError.code()
                : null;
        emitCompletionError("Failed to create pipeline metadata group: " + exception.getMessage(), errorCode);
    }

    private void emitCompletionError(String message, String errorCode) {
        SocketIoService socketIoService = EveryArrowConsolePlugin.getSocketIoService();
        if (socketIoService != null && requestId != null) {
            logger.debug("[SetupOrchestration] Emitting error completion for requestId {}: {}", requestId, message);
            socketIoService.emitSetupOrchestrationComplete(requestId, false, message, null, errorCode);
        } else {
            logger.error(
                    "[SetupOrchestration] CRITICAL: Cannot emit error completion - socketIoService: {}, requestId: {}, error: {}",
                    (socketIoService != null ? "available" : "null"), requestId, message);
        }
    }

    private void registerSetupRequest(ServiceCall serviceCall) {
        SocketIoService socketIoService = EveryArrowConsolePlugin.getSocketIoService();
        if (socketIoService == null) {
            return;
        }
        JsonObject params = serviceCall == null ? null : serviceCall.getParams();
        if (params == null
                || !params.has("customer_id")
                || params.get("customer_id").isJsonNull()
                || !params.get("customer_id").isJsonPrimitive()) {
            throw new IllegalArgumentException(
                    "Authenticated customer_id is required for setup orchestration");
        }
        socketIoService.registerSetupRequest(
                requestId,
                params.get("customer_id").getAsString());
    }
}
