package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.io.QualifiedResourceIdentity;
import com.everyarrow.dittoe.io.TargetResourceDefinition;
import com.everyarrow.dittoe.io.WriteStrategy;
import com.everyarrow.dittoe.io.database.servers.mssql.writer.strategy.MergeStrategy;
import com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.UpsertOnConflictStrategy;
import com.everyarrow.dittoe.utility.metadata.PipelineMetadataUtils;
import com.everyarrow.utilities.json.JsonUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.everyarrow.dittoe.schema.Field;
import org.everyarrow.dittoe.schema.Resource;
import org.everyarrow.dittoe.schema.SourceToTargetMapping;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Converts versioned wizard intent into protected executable PMDs without persisting or executing them. */
public final class WizardDraftPreparationService {
    public static final int CONTRACT_VERSION = 1;
    private static final int MAX_PIPELINES = 1_000;
    private static final int MAX_FIELDS_PER_PIPELINE = 5_000;

    private static final Set<String> DRAFT_KEYS = Set.of(
            "contract_version", "project_id", "name", "description",
            "source_customer_server_id", "target_customer_server_id",
            "perch_environment", "pipelines");
    private static final Set<String> PIPELINE_KEYS = Set.of(
            "client_entry_id", "pipeline_name", "source", "target", "field_mappings");
    private static final Set<String> SOURCE_KEYS = Set.of(
            "resource_reference", "field_selection", "strategy_id");
    private static final Set<String> TARGET_KEYS = Set.of(
            "mode", "resource_reference", "definition", "strategy_id");
    private static final Set<String> REFERENCE_KEYS = Set.of(
            "customer_server_id", "resource_name", "identity_properties");
    private static final Set<String> SELECTION_KEYS = Set.of("mode", "field_names");
    private static final Set<String> DEFINITION_KEYS = Set.of("resource_name", "resource_properties");
    private static final Set<String> MAPPING_KEYS = Set.of("source_field_name", "target_field_name");
    private static final Set<String> AUTHENTICATED_SCOPE_KEYS = Set.of(
            "_security", "auth_provider_id", "email", "principal_id", "client_id",
            "customer_id", "customer_principal_id", "console_id");

    private final DittoeResourceDiscoveryService connectionResolver;
    private final PipelineProtector pipelineProtector;

    public WizardDraftPreparationService() {
        this(new DittoeResourceDiscoveryService(), PostgresHelper::protectPipelineMetadata);
    }

    WizardDraftPreparationService(
            DittoeResourceDiscoveryService connectionResolver,
            PipelineProtector pipelineProtector) {
        this.connectionResolver = connectionResolver;
        this.pipelineProtector = pipelineProtector;
    }

    public PreparationResult prepare(JsonObject draft, String customerId) {
        return prepare(draft, customerId, count -> { });
    }

    public PreparationResult prepare(JsonObject draft, String customerId, java.util.function.IntConsumer progress) {
        validateUuid(customerId, "customer_id");
        validateExactKeys(draft, DRAFT_KEYS, "wizard_draft");
        requireVersion(draft);
        String projectId = requiredUuid(draft, "project_id");
        String groupName = requiredString(draft, "name");
        String description = optionalString(draft, "description", "");
        String perchEnvironment = requiredString(draft, "perch_environment");
        int sourceConnectionId = requiredPositiveInt(draft, "source_customer_server_id");
        int targetConnectionId = requiredPositiveInt(draft, "target_customer_server_id");
        JsonArray entries = requiredArray(draft, "pipelines");
        if (entries.isEmpty() || entries.size() > MAX_PIPELINES) {
            throw failure("INVALID_FIELD_SELECTION", "wizard_draft must contain between 1 and 1000 pipelines.");
        }

        DittoeResourceDiscoveryService.ResolvedConnection defaultSource =
                connectionResolver.resolveConnection(customerId, projectId, sourceConnectionId,
                        DittoeResourceDiscoveryService.Role.SOURCE, null);
        DittoeResourceDiscoveryService.ResolvedConnection defaultTarget =
                connectionResolver.resolveConnection(customerId, projectId, targetConnectionId,
                        DittoeResourceDiscoveryService.Role.TARGET, null);

        return connectionResolver.withConnector(defaultSource.connection(),
                DittoeResourceDiscoveryService.Role.SOURCE,
                sourceServer -> connectionResolver.withConnector(defaultTarget.connection(),
                        DittoeResourceDiscoveryService.Role.TARGET,
                        targetServer -> prepareWithConnectors(
                                draft,
                                customerId,
                                projectId,
                                groupName,
                                description,
                                perchEnvironment,
                                entries,
                                defaultSource,
                                defaultTarget,
                                sourceServer,
                                targetServer, progress)));
    }

    /** Prepares the same PMDs as creation, but returns only the safe review projection. */
    public JsonObject preview(JsonObject scopedParams) {
        String customerId = requiredUuid(scopedParams, "customer_id");
        JsonObject draft = scopedParams.deepCopy();
        AUTHENTICATED_SCOPE_KEYS.forEach(draft::remove);
        return prepare(draft, customerId).review();
    }

    private PreparationResult prepareWithConnectors(
            JsonObject draft,
            String customerId,
            String projectId,
            String groupName,
            String description,
            String perchEnvironment,
            JsonArray entries,
            DittoeResourceDiscoveryService.ResolvedConnection defaultSource,
            DittoeResourceDiscoveryService.ResolvedConnection defaultTarget,
            IOServer sourceServer,
            IOServer targetServer, java.util.function.IntConsumer progress) {
        requireCapability(sourceServer.supportsResourceCatalog(), "source resource catalog");
        requireCapability(sourceServer.supportsResourceIdentity(), "source qualified resource identity");
        requireCapability(sourceServer.supportsResourceFields(), "source resource fields");

        List<PreparedEntry> preparedEntries = new ArrayList<>();
        // Catalog discovery belongs to this preparation, not to each selected table.
        List<Resource> sourceCatalog = sourceServer.getResources();
        List<Resource> targetCatalog = null;
        boolean targetCatalogLoaded = false;
        Set<String> clientEntryIds = new HashSet<>();
        Set<String> pipelineNames = new HashSet<>();
        for (JsonElement entryElement : entries) {
            JsonObject entry = requiredObject(entryElement, "pipeline entry");
            validateExactKeys(entry, PIPELINE_KEYS, "pipeline entry");
            String clientEntryId = requiredUuid(entry, "client_entry_id");
            if (!clientEntryIds.add(clientEntryId)) {
                throw failure("INVALID_FIELD_SELECTION", "client_entry_id values must be unique.");
            }
            String pipelineName = requiredString(entry, "pipeline_name");
            if (!pipelineNames.add(pipelineName)) {
                throw failure("INVALID_FIELD_SELECTION", "pipeline_name values must be unique.");
            }

            JsonObject source = requiredObject(entry, "source");
            validateAllowedKeys(source, SOURCE_KEYS, "source");
            Integer sourceStrategyId = optionalPositiveInt(source, "strategy_id");
            DittoeResourceDiscoveryService.ResolvedConnection sourceResolution = sourceStrategyId == null
                    ? defaultSource
                    : connectionResolver.resolveConnection(customerId, projectId,
                            defaultSource.connection().customerServerId(),
                            DittoeResourceDiscoveryService.Role.SOURCE, sourceStrategyId);
            JsonObject sourceReference = requiredObject(source, "resource_reference");
            Resource sourceResource = resolveResource(
                    sourceServer, sourceCatalog, sourceReference, defaultSource.connection().customerServerId());
            List<Field> discoveredSourceFields = discoverFields(sourceServer, sourceResource, "source");
            List<Field> selectedSourceFields = selectFields(
                    discoveredSourceFields, requiredObject(source, "field_selection"), sourceResource.getResourceName());
            sourceResource.setFields(selectedSourceFields);
            sourceResource.setStrategy(sourceResolution.selectedStrategy().classPath());
            sourceResource.setServer(sourceServer);

            JsonObject target = requiredObject(entry, "target");
            validateAllowedKeys(target, TARGET_KEYS, "target");
            Integer targetStrategyId = optionalPositiveInt(target, "strategy_id");
            DittoeResourceDiscoveryService.ResolvedConnection targetResolution = targetStrategyId == null
                    ? defaultTarget
                    : connectionResolver.resolveConnection(customerId, projectId,
                            defaultTarget.connection().customerServerId(),
                            DittoeResourceDiscoveryService.Role.TARGET, targetStrategyId);
            TargetMode targetMode = targetMode(target);
            Resource targetResource;
            JsonObject normalizedTarget;
            List<Field> existingTargetFields = List.of();
            if (targetMode == TargetMode.EXISTING) {
                requireCapability(targetServer.supportsResourceCatalog(), "target resource catalog");
                requireCapability(targetServer.supportsResourceIdentity(), "target qualified resource identity");
                requireCapability(targetServer.supportsResourceFields(), "target resource fields");
                JsonObject targetReference = requiredObject(target, "resource_reference");
                if (!targetCatalogLoaded) {
                    targetCatalog = targetServer.getResources();
                    targetCatalogLoaded = true;
                }
                targetResource = resolveResource(
                        targetServer, targetCatalog, targetReference, defaultTarget.connection().customerServerId());
                existingTargetFields = discoverFields(targetServer, targetResource, "target");
                normalizedTarget = normalizedExistingTarget(
                        defaultTarget.connection().customerServerId(),
                        targetServer.getQualifiedResourceIdentity(targetResource));
            } else {
                JsonObject definition = requiredObject(target, "definition");
                validateExactKeys(definition, DEFINITION_KEYS, "target.definition");
                targetResource = validateNewTarget(targetServer, targetResolution, definition);
                normalizedTarget = normalizedDefinedTarget(targetResource);
            }
            targetResource.setStrategy(targetResolution.selectedStrategy().classPath());
            targetResource.setServer(targetServer);

            List<SourceToTargetMapping> mappings = buildMappings(
                    targetServer,
                    targetResolution.selectedStrategyClass(),
                    selectedSourceFields,
                    existingTargetFields,
                    targetMode,
                    requiredArray(entry, "field_mappings"),
                    sourceResource.getResourceName(),
                    targetResource.getResourceName());
            targetResource.setFields(mappings.stream().map(SourceToTargetMapping::getTargetField).toList());

            addRequiredMergeMetadata(
                    sourceServer,
                    targetServer,
                    sourceResource,
                    targetResource,
                    mappings,
                    discoveredSourceFields,
                    existingTargetFields,
                    targetMode,
                    targetResolution.selectedStrategyClass());

            JsonObject pmd = pipelineJson(
                    pipelineName,
                    sourceResource,
                    targetResource,
                    mappings,
                    defaultSource.connection().fadsType(),
                    defaultTarget.connection().fadsType());
            preparedEntries.add(new PreparedEntry(
                    clientEntryId,
                    pipelineName,
                    sourceResource,
                    targetResource,
                    normalizedTarget,
                    mappings,
                    pmd,
                    targetMode));
            progress.accept(preparedEntries.size());
        }

        Map<String, List<String>> dependencies = dependencyPlan(
                preparedEntries,
                sourceServer,
                targetServer,
                defaultTarget.connection().fadsType());
        JsonArray pmds = new JsonArray();
        preparedEntries.forEach(entry -> pmds.add(entry.pipelineMetadata()));
        PipelineDependencyGraph.Plan ordered;
        try {
            ordered = PipelineDependencyGraph.plan(pmds, dependencies);
        } catch (IllegalArgumentException exception) {
            throw new DittoeDiscoveryException(
                    "DISCOVERY_DRIFT",
                    "Discovered dependencies do not produce a valid wizard execution order.",
                    exception);
        }
        for (JsonElement pipelineElement : ordered.orderedPipelines()) {
            pipelineProtector.protect(
                    pipelineElement.getAsJsonObject(),
                    defaultSource.connection().supportedServerId(),
                    defaultTarget.connection().supportedServerId(),
                    true);
        }

        JsonObject review = reviewJson(
                draft,
                preparedEntries,
                ordered.dependencies(),
                ordered.executionOrder());
        return new PreparationResult(
                groupName,
                description,
                projectId,
                perchEnvironment,
                defaultSource.connection().customerServerId(),
                defaultTarget.connection().customerServerId(),
                ordered.orderedPipelines(),
                ordered.dependencies(),
                ordered.executionOrder(),
                review);
    }

    private static Resource resolveResource(IOServer server, List<Resource> resources, JsonObject reference, int expectedConnectionId) {
        validateExactKeys(reference, REFERENCE_KEYS, "resource_reference");
        if (requiredPositiveInt(reference, "customer_server_id") != expectedConnectionId) {
            throw failure("UNAUTHORIZED_CONNECTION", "Resource reference connection does not match the selected connection.");
        }
        String resourceName = requiredString(reference, "resource_name");
        Map<String, String> identityProperties = stringMap(
                requiredObject(reference, "identity_properties"), "identity_properties");
        if (!new LinkedHashSet<>(server.getResourceIdentityPropertyKeys()).equals(identityProperties.keySet())) {
            throw failure("INVALID_RESOURCE_REFERENCE",
                    "identity_properties must contain exactly the connector-declared identity keys.");
        }

        List<Resource> matches = new ArrayList<>();
        if (resources != null) {
            for (Resource resource : resources) {
                QualifiedResourceIdentity identity = server.getQualifiedResourceIdentity(resource);
                if (identity.resourceName().equals(resourceName)
                        && identity.identityProperties().equals(identityProperties)) {
                    matches.add(resource);
                }
            }
        }
        if (matches.isEmpty()) {
            throw failure("RESOURCE_NOT_FOUND", "The qualified resource was not found: " + resourceName);
        }
        if (matches.size() > 1) {
            throw failure("AMBIGUOUS_RESOURCE_IDENTITY",
                    "The qualified resource identity is ambiguous: " + resourceName);
        }
        Resource match = matches.getFirst();
        return new Resource(match.getResourceID(), match.getResourceName(), match.getServer(),
                new LinkedHashMap<>(match.getResourceProperties()), new ArrayList<>(match.getFields()));
    }

    private static List<Field> discoverFields(IOServer server, Resource resource, String role) {
        Map<String, List<Field>> fields = server.getResourcesFields(List.of(resource));
        if (fields == null || !fields.containsKey(resource.getResourceName())) {
            throw failure("FIELD_NOT_FOUND", "No " + role + " fields were returned for " + resource.getResourceName() + ".");
        }
        return List.copyOf(fields.get(resource.getResourceName()));
    }

    private static List<Field> selectFields(
            List<Field> discoveredFields,
            JsonObject selection,
            String resourceName) {
        validateAllowedKeys(selection, SELECTION_KEYS, "field_selection");
        String mode = requiredString(selection, "mode");
        JsonArray names = selection.has("field_names")
                ? requiredArray(selection, "field_names")
                : new JsonArray();
        if (names.size() > MAX_FIELDS_PER_PIPELINE) {
            throw failure("INVALID_FIELD_SELECTION", "Too many selected fields for " + resourceName + ".");
        }
        if ("ALL".equals(mode)) {
            if (!names.isEmpty()) {
                throw failure("INVALID_FIELD_SELECTION", "ALL field selection must not include field_names.");
            }
            return List.copyOf(discoveredFields);
        }
        if (!"EXPLICIT".equals(mode) || names.isEmpty()) {
            throw failure("INVALID_FIELD_SELECTION", "EXPLICIT field selection requires at least one field name.");
        }
        Map<String, Field> fieldsByName = exactFieldMap(discoveredFields, resourceName);
        List<Field> selected = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonElement nameElement : names) {
            String name = requiredString(nameElement, "field name");
            if (!seen.add(name)) {
                throw failure("INVALID_FIELD_SELECTION", "Duplicate selected field: " + name);
            }
            Field field = fieldsByName.get(name);
            if (field == null) {
                throw failure("FIELD_NOT_FOUND", "Selected field was not found: " + resourceName + "." + name);
            }
            selected.add(field);
        }
        return List.copyOf(selected);
    }

    private static Resource validateNewTarget(
            IOServer targetServer,
            DittoeResourceDiscoveryService.ResolvedConnection resolution,
            JsonObject definition) {
        if (!WriteStrategy.class.isAssignableFrom(resolution.selectedStrategyClass())) {
            throw failure("INVALID_STRATEGY_ROLE", "The selected target strategy is not writable.");
        }
        Class<? extends WriteStrategy> strategyClass =
                resolution.selectedStrategyClass().asSubclass(WriteStrategy.class);
        if (!targetServer.supportsNewTargetDefinition(strategyClass)) {
            throw failure("UNSUPPORTED_CAPABILITY",
                    "The connector and selected strategy cannot define a new target.");
        }
        TargetResourceDefinition requested = new TargetResourceDefinition(
                requiredString(definition, "resource_name"),
                stringMap(requiredObject(definition, "resource_properties"), "resource_properties"));
        TargetResourceDefinition validated;
        try {
            validated = targetServer.validateNewTargetDefinition(strategyClass, requested);
        } catch (com.everyarrow.dittoe.io.TargetDefinitionException exception) {
            throw new DittoeDiscoveryException("TARGET_DEFINITION_INVALID", exception.getMessage(), exception);
        } catch (IllegalArgumentException exception) {
            throw new DittoeDiscoveryException(
                    "TARGET_PROPERTY_REQUIRED",
                    "The target definition is invalid for the selected connector and strategy.",
                    exception);
        }
        Resource target = new Resource();
        target.setResourceName(validated.resourceName());
        target.setResourceProperties(new LinkedHashMap<>(validated.resourceProperties()));
        return target;
    }

    private static List<SourceToTargetMapping> buildMappings(
            IOServer targetServer,
            Class<?> strategyClass,
            List<Field> sourceFields,
            List<Field> existingTargetFields,
            TargetMode targetMode,
            JsonArray mappingsJson,
            String sourceResourceName,
            String targetResourceName) {
        if (mappingsJson.isEmpty() || mappingsJson.size() > MAX_FIELDS_PER_PIPELINE) {
            throw failure("INVALID_FIELD_SELECTION", "Each selected source field must have an explicit mapping.");
        }
        Map<String, Field> sourceByName = exactFieldMap(sourceFields, sourceResourceName);
        Map<String, Field> targetByName = targetMode == TargetMode.EXISTING
                ? exactFieldMap(existingTargetFields, targetResourceName)
                : Map.of();
        com.everyarrow.dittoe.io.FieldNameRules fieldRules = targetMode == TargetMode.DEFINE
                ? targetServer.getNewTargetDefinition(strategyClass.asSubclass(WriteStrategy.class))
                    .map(com.everyarrow.dittoe.io.NewTargetDefinition::fieldNameRules).orElse(null)
                : null;
        Set<String> mappedSources = new HashSet<>();
        Set<String> mappedTargets = new HashSet<>();
        List<SourceToTargetMapping> mappings = new ArrayList<>();
        for (JsonElement mappingElement : mappingsJson) {
            JsonObject mappingJson = requiredObject(mappingElement, "field mapping");
            validateExactKeys(mappingJson, MAPPING_KEYS, "field mapping");
            String sourceName = requiredString(mappingJson, "source_field_name");
            String targetName = requiredString(mappingJson, "target_field_name");
            Field sourceField = sourceByName.get(sourceName);
            if (sourceField == null) {
                throw failure("FIELD_NOT_FOUND", "Mapped source field was not selected: " + sourceName);
            }
            if (!mappedSources.add(sourceName) || !mappedTargets.add(targetName)) {
                throw failure("INVALID_FIELD_SELECTION", "Field mappings must be one-to-one.");
            }
            Field targetField;
            if (targetMode == TargetMode.EXISTING) {
                targetField = targetByName.get(targetName);
                if (targetField == null) {
                    throw failure("FIELD_NOT_FOUND", "Mapped target field was not found: " + targetName);
                }
            } else {
                if (fieldRules != null) {
                    try {
                        fieldRules.validate(targetName);
                    } catch (com.everyarrow.dittoe.io.TargetDefinitionException exception) {
                        throw new DittoeDiscoveryException("TARGET_DEFINITION_INVALID", exception.getMessage(), exception);
                    }
                }
                targetField = copyField(sourceField, targetName);
                try {
                    targetField.setDataType(targetServer.getTargetDataType(sourceField.getDataType()));
                } catch (IllegalArgumentException exception) {
                    throw failure("UNSUPPORTED_TARGET_DATATYPE",
                            "The selected connector cannot represent source datatype " + sourceField.getDataType() + ".");
                }
            }
            mappings.add(new SourceToTargetMapping(sourceField, targetField));
        }
        if (!mappedSources.equals(sourceByName.keySet())) {
            throw failure("INVALID_FIELD_SELECTION", "Each selected source field must be mapped exactly once.");
        }
        return List.copyOf(mappings);
    }

    private static void addRequiredMergeMetadata(
            IOServer sourceServer,
            IOServer targetServer,
            Resource sourceResource,
            Resource targetResource,
            List<SourceToTargetMapping> mappings,
            List<Field> discoveredSourceFields,
            List<Field> existingTargetFields,
            TargetMode targetMode,
            Class<?> strategyClass) {
        boolean postgresUpsert = UpsertOnConflictStrategy.class.isAssignableFrom(strategyClass);
        boolean merge = MergeStrategy.class.isAssignableFrom(strategyClass);
        if (!postgresUpsert && !merge) {
            return;
        }
        IOServer metadataServer = targetMode == TargetMode.EXISTING ? targetServer : sourceServer;
        Resource metadataResource = targetMode == TargetMode.EXISTING ? targetResource : sourceResource;
        requireCapability(metadataServer.supportsMergeProperties(), "merge metadata required by the selected strategy");
        Map<String, Map<String, String>> discovered =
                metadataServer.getPropertiesForMerge(List.of(metadataResource));
        Map<String, String> properties = discovered == null
                ? Map.of()
                : discovered.getOrDefault(metadataResource.getResourceName(), Map.of());
        targetResource.getResourceProperties().putAll(properties);
        String matchColumns = targetResource.getResourceProperties().get(MergeStrategy.MERGE_MATCH_COLUMNS);
        if (matchColumns == null || matchColumns.isBlank()) {
            throw failure("INVALID_STRATEGY_CONFIGURATION",
                    "The selected write strategy requires merge-key metadata for "
                            + targetResource.getResourceName() + ".");
        }
        Map<String, String> mappedTargetNames = new LinkedHashMap<>();
        mappings.forEach(mapping -> mappedTargetNames.put(
                mapping.getSourceField().getName(), mapping.getTargetField().getName()));
        List<Field> mergeMetadataFields = targetMode == TargetMode.EXISTING
                ? existingTargetFields
                : discoveredSourceFields;
        String delimitedMatchColumns = "," + matchColumns + ",";
        boolean commaBearingDiscoveredIdentifier = matchColumns.contains(",")
                && mergeMetadataFields.stream()
                .map(Field::getName)
                .filter(name -> name.contains(","))
                .anyMatch(name -> delimitedMatchColumns.contains("," + name + ","));
        if (commaBearingDiscoveredIdentifier) {
            throw failure("INVALID_STRATEGY_CONFIGURATION",
                    "The selected write strategy has a merge key that cannot be represented safely.");
        }
        boolean commaBearingMappedIdentifier = matchColumns.contains(",")
                && (targetMode == TargetMode.DEFINE
                ? mappedTargetNames.containsKey(matchColumns)
                : mappings.stream().anyMatch(mapping ->
                mapping.getTargetField().getName().equals(matchColumns)));
        if (commaBearingMappedIdentifier) {
            throw failure("INVALID_STRATEGY_CONFIGURATION",
                    "The selected write strategy has a merge key that cannot be represented safely.");
        }
        List<String> effectiveMatchColumns = new ArrayList<>();
        for (String matchColumn : matchColumns.split(",", -1)) {
            if (!representableMergeKey(matchColumn)) {
                throw failure("INVALID_STRATEGY_CONFIGURATION",
                        "The selected write strategy has a merge key that cannot be represented safely.");
            }
            String effectiveColumn = targetMode == TargetMode.DEFINE
                    ? mappedTargetNames.get(matchColumn)
                    : matchColumn;
            if (effectiveColumn == null || effectiveColumn.isEmpty()
                    || mappings.stream().noneMatch(mapping ->
                    mapping.getTargetField().getName().equals(effectiveColumn))) {
                throw failure("INVALID_STRATEGY_CONFIGURATION",
                        "The selected write strategy requires a merge key that is not mapped to the target.");
            }
            if (!representableMergeKey(effectiveColumn)) {
                throw failure("INVALID_STRATEGY_CONFIGURATION",
                        "The selected write strategy has a mapped merge key that cannot be represented safely.");
            }
            effectiveMatchColumns.add(effectiveColumn);
        }
        targetResource.getResourceProperties().put(
                MergeStrategy.MERGE_MATCH_COLUMNS, String.join(",", effectiveMatchColumns));
        if (postgresUpsert) {
            if (targetMode == TargetMode.DEFINE) {
                targetResource.getResourceProperties().put(
                        UpsertOnConflictStrategy.UPSERT_CONFLICT_CONSTRAINT,
                        targetResource.getResourceName() + "_pkey");
            } else {
                targetResource.getResourceProperties().putIfAbsent(
                    UpsertOnConflictStrategy.UPSERT_CONFLICT_CONSTRAINT,
                    targetResource.getResourceName() + "_pkey");
            }
        }
    }

    private static boolean representableMergeKey(String value) {
        return value.equals(value.trim()) && !value.contains(",");
    }

    private static Map<String, List<String>> dependencyPlan(
            List<PreparedEntry> entries,
            IOServer sourceServer,
            IOServer targetServer,
            String targetFadsType) {
        Map<String, List<String>> dependencies = new LinkedHashMap<>();
        entries.forEach(entry -> dependencies.put(entry.pipelineName(), List.of()));
        if (entries.size() < 2 || !"Database".equalsIgnoreCase(targetFadsType)) {
            return dependencies;
        }

        Map<String, List<PreparedEntry>> sourceByName = entriesByResourceName(entries, true);
        Map<String, List<PreparedEntry>> targetByName = entriesByResourceName(entries, false);
        for (PreparedEntry entry : entries) {
            boolean existing = entry.targetMode() == TargetMode.EXISTING;
            IOServer server = existing ? targetServer : sourceServer;
            Resource resource = existing ? entry.targetResource() : entry.sourceResource();
            Map<String, List<PreparedEntry>> candidates = existing ? targetByName : sourceByName;
            requireCapability(server.supportsResourceDependencies(),
                    "dependency metadata required for multi-pipeline database preparation");
            Map<String, List<String>> discovered = server.getResourcesDependencies(List.of(resource));
            List<String> names = discovered == null
                    ? List.of()
                    : discovered.getOrDefault(resource.getResourceName(), List.of());
            List<String> pipelineDependencies = new ArrayList<>();
            for (String dependencyName : names) {
                List<PreparedEntry> matches = candidates.getOrDefault(dependencyName, List.of());
                if (matches.size() > 1) {
                    throw failure("AMBIGUOUS_RESOURCE_IDENTITY",
                            "Dependency metadata is ambiguous for resource name: " + dependencyName);
                }
                if (matches.size() == 1) {
                    pipelineDependencies.add(matches.getFirst().pipelineName());
                }
            }
            dependencies.put(entry.pipelineName(), List.copyOf(pipelineDependencies));
        }
        return dependencies;
    }

    private static Map<String, List<PreparedEntry>> entriesByResourceName(
            List<PreparedEntry> entries,
            boolean source) {
        Map<String, List<PreparedEntry>> result = new HashMap<>();
        for (PreparedEntry entry : entries) {
            String name = source
                    ? entry.sourceResource().getResourceName()
                    : entry.targetResource().getResourceName();
            result.computeIfAbsent(name, ignored -> new ArrayList<>()).add(entry);
        }
        return result;
    }

    private static JsonObject pipelineJson(
            String pipelineName,
            Resource source,
            Resource target,
            List<SourceToTargetMapping> mappings,
            String sourceFadsType,
            String targetFadsType) {
        JsonObject pipeline = new JsonObject();
        pipeline.addProperty("shortName", pipelineName);
        pipeline.addProperty("description", "Pipeline generated from the EveryArrow wizard");
        pipeline.addProperty("templateType", sourceFadsType + "To" + targetFadsType);
        pipeline.add("globalProperties", new JsonObject());
        pipeline.add("behaviors", defaultBehaviors());
        pipeline.add("sourceResourceToProcess", PipelineMetadataUtils.serializeResource(source, true));
        pipeline.add("targetResourceToProcess", PipelineMetadataUtils.serializeResource(target, false));
        pipeline.add("S2TMap", PipelineMetadataUtils.serializeS2TMap(mappings));
        return pipeline;
    }

    private static JsonArray defaultBehaviors() {
        JsonArray behaviors = new JsonArray();
        behaviors.add(behavior("SourceRetrieval", "Used to retrieve data from the source resource"));
        behaviors.add(behavior("TargetInsertUpdate", "Used to write data to the target resource"));
        behaviors.add(behavior("Instrumentation", "Used for pipeline instrumentation"));
        behaviors.add(behavior("Transformation", "Apply transformation using DEAL"));
        return behaviors;
    }

    private static JsonObject behavior(String type, String description) {
        JsonObject behavior = new JsonObject();
        behavior.addProperty("behaviorType", type);
        behavior.addProperty("name", type);
        behavior.addProperty("description", description);
        behavior.add("properties", new JsonObject());
        return behavior;
    }

    private static JsonObject reviewJson(
            JsonObject draft,
            List<PreparedEntry> entries,
            Map<String, List<String>> dependencies,
            List<String> executionOrder) {
        JsonObject review = new JsonObject();
        review.addProperty("contract_version", CONTRACT_VERSION);
        review.addProperty("name", requiredString(draft, "name"));
        JsonArray reviewedEntries = new JsonArray();
        for (PreparedEntry entry : entries) {
            JsonObject item = new JsonObject();
            item.addProperty("client_entry_id", entry.clientEntryId());
            item.addProperty("pipeline_name", entry.pipelineName());
            item.add("source", normalizedSource(entry.sourceResource()));
            item.add("target", entry.normalizedTarget());
            JsonArray mappings = new JsonArray();
            for (SourceToTargetMapping mapping : entry.mappings()) {
                JsonObject mappingJson = new JsonObject();
                mappingJson.addProperty("source_field_name", mapping.getSourceField().getName());
                mappingJson.addProperty("target_field_name", mapping.getTargetField().getName());
                mappingJson.addProperty("source_data_type", mapping.getSourceField().getDataType().name());
                mappingJson.addProperty("target_data_type", mapping.getTargetField().getDataType().name());
                mappings.add(mappingJson);
            }
            item.add("field_mappings", mappings);
            reviewedEntries.add(item);
        }
        review.add("pipelines", reviewedEntries);
        review.add("dependencies", JsonUtils.getGson().toJsonTree(dependencies));
        review.add("execution_order", JsonUtils.getGson().toJsonTree(executionOrder));
        review.add("warnings", new JsonArray());
        review.addProperty("preparation_fingerprint",
                fingerprint(reviewedEntries, dependencies, executionOrder));
        return review;
    }

    private static JsonObject normalizedSource(Resource resource) {
        JsonObject source = new JsonObject();
        source.add("resource_reference", referenceJson(resource));
        JsonArray fields = new JsonArray();
        resource.getFields().forEach(field -> fields.add(field.getName()));
        source.add("selected_field_names", fields);
        return source;
    }

    private static JsonObject normalizedExistingTarget(int connectionId, QualifiedResourceIdentity identity) {
        JsonObject target = new JsonObject();
        target.addProperty("mode", TargetMode.EXISTING.name());
        target.add("resource_reference", referenceJson(connectionId, identity));
        return target;
    }

    private static JsonObject normalizedDefinedTarget(Resource resource) {
        JsonObject target = new JsonObject();
        target.addProperty("mode", TargetMode.DEFINE.name());
        JsonObject definition = new JsonObject();
        definition.addProperty("resource_name", resource.getResourceName());
        JsonObject properties = new JsonObject();
        resource.getResourceProperties().forEach(properties::addProperty);
        definition.add("resource_properties", properties);
        target.add("definition", definition);
        return target;
    }

    private static JsonObject referenceJson(Resource resource) {
        IOServer server = (IOServer) resource.getServer();
        return referenceJson(server.getId(), server.getQualifiedResourceIdentity(resource));
    }

    private static JsonObject referenceJson(int connectionId, QualifiedResourceIdentity identity) {
        JsonObject reference = new JsonObject();
        reference.addProperty("customer_server_id", connectionId);
        reference.addProperty("resource_name", identity.resourceName());
        JsonObject properties = new JsonObject();
        identity.identityProperties().forEach(properties::addProperty);
        reference.add("identity_properties", properties);
        return reference;
    }

    private static String fingerprint(
            JsonArray reviewedEntries,
            Map<String, List<String>> dependencies,
            List<String> executionOrder) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((reviewedEntries
                    + JsonUtils.getGson().toJson(dependencies)
                    + JsonUtils.getGson().toJson(executionOrder))
                    .getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (Exception exception) {
            throw new DittoeDiscoveryException(
                    "DISCOVERY_FAILED", "Unable to fingerprint the prepared wizard draft.", exception);
        }
    }

    private static Field copyField(Field source, String name) {
        Field copy = new Field(name, source.getDataType(), source.isNullable());
        copy.setDescription(source.getDescription());
        return copy;
    }

    private static Map<String, Field> exactFieldMap(List<Field> fields, String resourceName) {
        Map<String, Field> result = new LinkedHashMap<>();
        for (Field field : fields) {
            if (field == null || field.getName() == null || field.getName().isBlank()) {
                throw failure("FIELD_NOT_FOUND", "A connector returned an unnamed field for " + resourceName + ".");
            }
            if (result.put(field.getName(), field) != null) {
                throw failure("FIELD_NOT_FOUND", "A connector returned duplicate field names for " + resourceName + ".");
            }
        }
        return result;
    }

    private static TargetMode targetMode(JsonObject target) {
        String mode = requiredString(target, "mode");
        try {
            TargetMode result = TargetMode.valueOf(mode);
            if (result == TargetMode.EXISTING && (!target.has("resource_reference") || target.has("definition"))) {
                throw new IllegalArgumentException();
            }
            if (result == TargetMode.DEFINE && (!target.has("definition") || target.has("resource_reference"))) {
                throw new IllegalArgumentException();
            }
            return result;
        } catch (IllegalArgumentException exception) {
            throw failure("TARGET_PROPERTY_REQUIRED",
                    "target must use exactly one supported mode: EXISTING or DEFINE.");
        }
    }

    private static void requireVersion(JsonObject draft) {
        if (requiredPositiveInt(draft, "contract_version") != CONTRACT_VERSION) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Unsupported wizard_draft contract version.");
        }
    }

    private static void requireCapability(boolean supported, String capability) {
        if (!supported) {
            throw failure("UNSUPPORTED_CAPABILITY", "The connector does not support " + capability + ".");
        }
    }

    private static void validateExactKeys(JsonObject object, Set<String> expected, String name) {
        if (object == null || !object.keySet().equals(expected)) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", name + " does not match contract version 1.");
        }
    }

    private static void validateAllowedKeys(JsonObject object, Set<String> allowed, String name) {
        if (object == null || !allowed.containsAll(object.keySet())) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", name + " contains an unsupported property.");
        }
    }

    private static JsonObject requiredObject(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Missing or invalid object: " + key);
        }
        return parent.getAsJsonObject(key);
    }

    private static JsonObject requiredObject(JsonElement element, String name) {
        if (element == null || !element.isJsonObject()) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Invalid " + name + ".");
        }
        return element.getAsJsonObject();
    }

    private static JsonArray requiredArray(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonArray()) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Missing or invalid array: " + key);
        }
        return parent.getAsJsonArray(key);
    }

    private static String requiredString(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || parent.get(key).isJsonNull()
                || !parent.get(key).isJsonPrimitive()
                || !parent.get(key).getAsJsonPrimitive().isString()) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Missing or invalid string: " + key);
        }
        String value = parent.get(key).getAsString();
        if (value.isBlank()) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Missing or invalid string: " + key);
        }
        return value;
    }

    private static String requiredString(JsonElement element, String name) {
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()
                || element.getAsString().isBlank()) {
            throw failure("INVALID_FIELD_SELECTION", "Invalid " + name + ".");
        }
        return element.getAsString();
    }

    private static String optionalString(JsonObject parent, String key, String defaultValue) {
        if (!parent.has(key) || parent.get(key).isJsonNull()) {
            return defaultValue;
        }
        if (!parent.get(key).isJsonPrimitive() || !parent.get(key).getAsJsonPrimitive().isString()) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Invalid string: " + key);
        }
        return parent.get(key).getAsString();
    }

    private static int requiredPositiveInt(JsonObject parent, String key) {
        try {
            int value = parent.get(key).getAsInt();
            if (value <= 0) {
                throw new NumberFormatException();
            }
            return value;
        } catch (RuntimeException exception) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Missing or invalid positive integer: " + key);
        }
    }

    private static Integer optionalPositiveInt(JsonObject parent, String key) {
        return parent.has(key) ? requiredPositiveInt(parent, key) : null;
    }

    private static String requiredUuid(JsonObject parent, String key) {
        String value = requiredString(parent, key);
        validateUuid(value, key);
        return value;
    }

    private static void validateUuid(String value, String key) {
        try {
            UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw failure("DRAFT_CONTRACT_UNSUPPORTED", "Missing or invalid UUID: " + key);
        }
    }

    private static Map<String, String> stringMap(JsonObject object, String name) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            JsonElement value = entry.getValue();
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw failure("DRAFT_CONTRACT_UNSUPPORTED", name + " values must be strings.");
            }
            result.put(entry.getKey(), value.getAsString());
        }
        return result;
    }

    private static DittoeDiscoveryException failure(String code, String message) {
        return new DittoeDiscoveryException(code, message);
    }

    public record PreparationResult(
            String name,
            String description,
            String projectId,
            String perchEnvironment,
            int sourceConnectionId,
            int targetConnectionId,
            JsonArray pipelineMetadataList,
            Map<String, List<String>> dependencies,
            List<String> executionOrder,
            JsonObject review) {
        public PreparationResult {
            pipelineMetadataList = pipelineMetadataList.deepCopy();
            Map<String, List<String>> copiedDependencies = new LinkedHashMap<>();
            dependencies.forEach((pipelineName, values) -> copiedDependencies.put(pipelineName, List.copyOf(values)));
            dependencies = Collections.unmodifiableMap(copiedDependencies);
            executionOrder = List.copyOf(executionOrder);
            review = review.deepCopy();
        }

        public void applyTo(JsonObject params) {
            params.addProperty("name", name);
            params.addProperty("description", description);
            params.addProperty("project_id", projectId);
            params.addProperty("perch_environment", perchEnvironment);
            params.addProperty("source_server_id", sourceConnectionId);
            params.addProperty("target_server_id", targetConnectionId);
            params.add("pipeline_metadata_list", pipelineMetadataList.deepCopy());
            params.add("dependencies", JsonUtils.getGson().toJsonTree(dependencies));
            params.add("execution_order", JsonUtils.getGson().toJsonTree(executionOrder));
            params.remove("wizard_draft");
        }
    }

    @FunctionalInterface
    interface PipelineProtector {
        void protect(JsonObject pipeline, int sourceSupportedServerId, int targetSupportedServerId, boolean encrypt);
    }

    private enum TargetMode {
        EXISTING,
        DEFINE
    }

    private record PreparedEntry(
            String clientEntryId,
            String pipelineName,
            Resource sourceResource,
            Resource targetResource,
            JsonObject normalizedTarget,
            List<SourceToTargetMapping> mappings,
            JsonObject pipelineMetadata,
            TargetMode targetMode) {
    }
}
