package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.io.NewTargetDefinition;
import com.everyarrow.dittoe.io.QualifiedResourceIdentity;
import com.everyarrow.dittoe.io.QualifiedResourceFieldProvider;
import com.everyarrow.dittoe.io.ReadStrategy;
import com.everyarrow.dittoe.io.ResourcePresentation;
import com.everyarrow.dittoe.io.ResourceDiscoveryProgress;
import com.everyarrow.dittoe.io.ResourcePropertyDescriptor;
import com.everyarrow.dittoe.io.TargetPropertyDescriptor;
import com.everyarrow.dittoe.io.WriteStrategy;
import com.everyarrow.dittoe.utility.metadata.PipelineMetadataUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.everyarrow.dittoe.schema.Field;
import org.everyarrow.dittoe.schema.Resource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Authorized, read-only DITTOE discovery over saved project connections.
 *
 * <p>The connector remains authoritative for catalog, presentation, qualified
 * identity, fields, and new-target capability. The database registries remain
 * authoritative for connection/project scope and selectable strategies.</p>
 */
public final class DittoeResourceDiscoveryService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(DittoeResourceDiscoveryService.class);
    public static final int CONTRACT_VERSION = 1;

    private static final Set<String> SCOPE_KEYS = Set.of(
            "customer_id", "_security", "auth_provider_id", "email", "principal_id",
            "client_id", "customer_principal_id", "console_id");
    private static final Set<String> DISCOVERY_KEYS = requestKeys(
            "contract_version", "project_id", "customer_server_id", "role");
    private static final Set<String> FIELD_KEYS = requestKeys(
            "contract_version", "project_id", "role", "resource_reference");
    private static final Set<String> REFERENCE_KEYS = Set.of(
            "customer_server_id", "resource_name", "identity_properties");

    private final DittoeDiscoveryRepository repository;
    private final ConnectorFactory connectorFactory;
    private final ClassLoader connectorClassLoader;

    public DittoeResourceDiscoveryService() {
        this(new JdbcDittoeDiscoveryRepository(), DittoeResourceDiscoveryService::openConnector,
                DittoeResourceDiscoveryService.class.getClassLoader());
    }

    DittoeResourceDiscoveryService(
            DittoeDiscoveryRepository repository,
            ConnectorFactory connectorFactory,
            ClassLoader connectorClassLoader) {
        this.repository = repository;
        this.connectorFactory = connectorFactory;
        this.connectorClassLoader = connectorClassLoader;
    }

    public JsonObject discover(JsonObject request) {
        return discover(request, progress -> { });
    }

    public JsonObject discover(JsonObject request, Consumer<ResourceDiscoveryProgress> progress) {
        validateRequestKeys(request, DISCOVERY_KEYS);
        RequestContext context = requestContext(request, requiredPositiveInt(request, "customer_server_id"));
        ResolvedConnection resolved = resolveConnection(
                context.customerId(), context.projectId(), context.customerServerId(), context.role(), null);

        progress.accept(new ResourceDiscoveryProgress("Connecting to " + resolved.connection().connectorName(), 0));
        return withConnector(resolved.connection(), context.role(), server -> {
            JsonObject response = responseHeader(resolved, context.role());
            addCapabilities(response, server, resolved.selectedStrategyClass());
            ResourcePresentation presentation = presentation(server);
            response.add("presentation", presentationJson(server, presentation));
            response.add("strategy", strategyJson(resolved));
            progress.accept(new ResourceDiscoveryProgress("Reading connector capabilities and target options", 0));
            response.add("target_definition", targetDefinitionJson(
                    server, context.role(), resolved.selectedStrategyClass()));
            response.add("resources", resourcesJson(server, resolved.connection(), presentation, progress));
            return response;
        });
    }

    public JsonObject fields(JsonObject request) {
        validateRequestKeys(request, FIELD_KEYS);
        JsonObject reference = requiredObject(request, "resource_reference");
        validateExactKeys(reference, REFERENCE_KEYS, "resource_reference");
        int customerServerId = requiredPositiveInt(reference, "customer_server_id");
        RequestContext context = requestContext(request, customerServerId);
        ResolvedConnection resolved = resolveConnection(
                context.customerId(), context.projectId(), context.customerServerId(), context.role(), null);

        return withConnector(resolved.connection(), context.role(), server -> {
            requireCapability(server.supportsResourceCatalog(), "resource catalog");
            requireCapability(server.supportsResourceIdentity(), "qualified resource identity");
            requireCapability(server.supportsResourceFields(), "resource fields");

            String resourceName = requiredString(reference, "resource_name");
            Map<String, String> requestedIdentity = stringMap(
                    requiredObject(reference, "identity_properties"), "identity_properties");
            validateIdentityShape(server, requestedIdentity);
            QualifiedResourceIdentity identity = new QualifiedResourceIdentity(resourceName, requestedIdentity);
            List<Field> fields;
            long lookupStarted = System.nanoTime();
            long lookupFinished = lookupStarted;
            boolean direct = server instanceof QualifiedResourceFieldProvider;
            try {
                if (server instanceof QualifiedResourceFieldProvider provider) {
                    fields = provider.getResourceFields(identity)
                            .orElseThrow(() -> failure("RESOURCE_NOT_FOUND", "The qualified resource was not found or has no discoverable schema."));
                } else {
                    Resource resource = resolveResource(server, resourceName, requestedIdentity);
                    lookupFinished = System.nanoTime();
                    identity = server.getQualifiedResourceIdentity(resource);
                    Map<String, List<Field>> discoveredFields = server.getResourcesFields(List.of(resource));
                    fields = discoveredFields == null ? List.of()
                            : discoveredFields.getOrDefault(resource.getResourceName(), List.of());
                }
            } finally {
                if (!direct && lookupFinished == lookupStarted) lookupFinished = System.nanoTime();
                LOG.info("DITTOE field discovery connector={} role={} direct={} lookupMs={} fieldsMs={}",
                        server.getClass().getSimpleName(), context.role(), direct,
                        (lookupFinished - lookupStarted) / 1_000_000,
                        (System.nanoTime() - lookupFinished) / 1_000_000);
            }

            JsonObject response = new JsonObject();
            response.addProperty("contract_version", CONTRACT_VERSION);
            response.add("resource_reference", resourceReferenceJson(
                    resolved.connection(), identity));
            JsonArray fieldArray = new JsonArray();
            for (Field field : fields) {
                JsonObject fieldJson = new JsonObject();
                fieldJson.addProperty("name", field.getName());
                fieldJson.addProperty("data_type",
                        field.getDataType() == null ? null : field.getDataType().name());
                fieldJson.addProperty("nullable", field.isNullable());
                fieldArray.add(fieldJson);
            }
            response.add("fields", fieldArray);
            return response;
        });
    }

    ResolvedConnection resolveConnection(
            String customerId,
            String projectId,
            int customerServerId,
            Role role,
            Integer selectedStrategyId) {
        DittoeDiscoveryRepository.SavedConnection connection = repository.findScopedConnection(
                        customerId, projectId, customerServerId)
                .orElseGet(() -> {
                    if (repository.connectionExists(customerServerId)) {
                        throw failure("UNAUTHORIZED_CONNECTION",
                                "The saved connection is not authorized for this customer and project.");
                    }
                    throw failure("CONNECTION_NOT_FOUND", "The saved connection was not found.");
                });
        List<DittoeDiscoveryRepository.RegisteredStrategy> strategies = repository.findStrategies(
                connection.supportedServerId(), role);
        List<DittoeDiscoveryRepository.RegisteredStrategy> defaults = strategies.stream()
                .filter(DittoeDiscoveryRepository.RegisteredStrategy::defaultStrategy)
                .toList();
        if (defaults.isEmpty()) {
            throw failure("STRATEGY_DEFAULT_MISSING",
                    "No default strategy is registered for the requested connection role.");
        }
        if (defaults.size() > 1) {
            throw failure("STRATEGY_DEFAULT_AMBIGUOUS",
                    "More than one default strategy is registered for the requested connection role.");
        }

        Map<Integer, Class<?>> strategyClasses = new LinkedHashMap<>();
        for (DittoeDiscoveryRepository.RegisteredStrategy strategy : strategies) {
            strategyClasses.put(strategy.id(), loadStrategy(strategy, role));
        }
        DittoeDiscoveryRepository.RegisteredStrategy selectedStrategy = selectedStrategyId == null
                ? defaults.get(0)
                : strategies.stream()
                        .filter(strategy -> strategy.id() == selectedStrategyId)
                        .findFirst()
                        .orElseThrow(() -> failure(
                                "INVALID_STRATEGY_ROLE",
                                "The selected strategy is not registered for this connection and role."));
        return new ResolvedConnection(
                connection,
                strategies,
                defaults.get(0),
                selectedStrategy,
                strategyClasses.get(selectedStrategy.id()));
    }

    private Class<?> loadStrategy(
            DittoeDiscoveryRepository.RegisteredStrategy strategy,
            Role role) {
        if (strategy.classPath() == null || strategy.classPath().isBlank()) {
            throw failure("STRATEGY_CLASS_UNAVAILABLE",
                    "A registered strategy class is unavailable for the requested connection role.");
        }
        try {
            Class<?> strategyClass = Class.forName(strategy.classPath(), false, connectorClassLoader);
            Class<?> expectedType = role == Role.SOURCE ? ReadStrategy.class : WriteStrategy.class;
            if (!expectedType.isAssignableFrom(strategyClass)) {
                throw failure("STRATEGY_ROLE_MISMATCH",
                        "A registered strategy does not match the requested connection role.");
            }
            return strategyClass;
        } catch (ClassNotFoundException | LinkageError | SecurityException exception) {
            throw new DittoeDiscoveryException(
                    "STRATEGY_CLASS_UNAVAILABLE",
                    "A registered strategy class is unavailable for the requested connection role.",
                    exception);
        }
    }

    private JsonArray resourcesJson(
            IOServer server,
            DittoeDiscoveryRepository.SavedConnection connection,
            ResourcePresentation presentation,
            Consumer<ResourceDiscoveryProgress> progress) {
        JsonArray resources = new JsonArray();
        if (!server.supportsResourceCatalog()) {
            return resources;
        }
        requireCapability(server.supportsResourceIdentity(), "qualified resource identity");

        Set<String> safePropertyKeys = new LinkedHashSet<>();
        for (ResourcePropertyDescriptor descriptor : presentation.resourceProperties()) {
            safePropertyKeys.add(descriptor.key());
        }
        safePropertyKeys.addAll(server.getResourceIdentityPropertyKeys());

        List<Resource> discovered = server.getResourcesWithProgress(progress);
        if (discovered != null) {
            for (Resource resource : discovered) {
                QualifiedResourceIdentity identity = server.getQualifiedResourceIdentity(resource);
                JsonObject item = new JsonObject();
                item.add("reference", resourceReferenceJson(connection, identity));
                JsonObject properties = new JsonObject();
                Map<String, String> rawProperties = resource.getResourceProperties() == null
                        ? Map.of()
                        : resource.getResourceProperties();
                for (String key : safePropertyKeys) {
                    if (rawProperties.containsKey(key)) {
                        properties.addProperty(key, rawProperties.get(key));
                    }
                }
                item.add("properties", properties);
                resources.add(item);
            }
        }
        return resources;
    }

    private static Resource resolveResource(
            IOServer server,
            String resourceName,
            Map<String, String> requestedIdentity) {
        List<Resource> matches = new ArrayList<>();
        List<Resource> resources = server.getResources();
        if (resources != null) {
            for (Resource resource : resources) {
                QualifiedResourceIdentity identity = server.getQualifiedResourceIdentity(resource);
                if (identity.resourceName().equals(resourceName)
                        && identity.identityProperties().equals(requestedIdentity)) {
                    matches.add(resource);
                }
            }
        }
        if (matches.isEmpty()) {
            throw failure("RESOURCE_NOT_FOUND", "The qualified resource was not found.");
        }
        if (matches.size() > 1) {
            throw failure("AMBIGUOUS_RESOURCE_IDENTITY",
                    "The qualified resource identity matched more than one resource.");
        }
        return matches.get(0);
    }

    private static void validateIdentityShape(IOServer server, Map<String, String> identity) {
        List<String> declaredKeys = server.getResourceIdentityPropertyKeys();
        if (!new LinkedHashSet<>(declaredKeys).equals(identity.keySet())) {
            throw failure("INVALID_RESOURCE_REFERENCE",
                    "identity_properties must contain exactly the connector-declared identity keys.");
        }
    }

    private static JsonObject responseHeader(ResolvedConnection resolved, Role role) {
        JsonObject response = new JsonObject();
        response.addProperty("contract_version", CONTRACT_VERSION);
        JsonObject connection = new JsonObject();
        connection.addProperty("customer_server_id", resolved.connection().customerServerId());
        connection.addProperty("supported_server_id", resolved.connection().supportedServerId());
        connection.addProperty("name", resolved.connection().name());
        connection.addProperty("fads_type", resolved.connection().fadsType());
        response.add("connection", connection);
        response.addProperty("role", role.name());
        return response;
    }

    private static void addCapabilities(JsonObject response, IOServer server, Class<?> defaultStrategyClass) {
        JsonObject capabilities = new JsonObject();
        capabilities.addProperty("resource_catalog", server.supportsResourceCatalog());
        capabilities.addProperty("resource_fields", server.supportsResourceFields());
        capabilities.addProperty("resource_presentation", server.supportsResourcePresentation());
        capabilities.addProperty("orchestration_metadata", server.supportsOrchestrationMetadata());
        capabilities.addProperty("resource_dependencies", server.supportsResourceDependencies());
        capabilities.addProperty("merge_properties", server.supportsMergeProperties());
        capabilities.addProperty("new_target_definition",
                defaultStrategyClass != null
                        && WriteStrategy.class.isAssignableFrom(defaultStrategyClass)
                        && server.supportsNewTargetDefinition(defaultStrategyClass.asSubclass(WriteStrategy.class)));
        response.add("capabilities", capabilities);
    }

    private static ResourcePresentation presentation(IOServer server) {
        return server.supportsResourcePresentation()
                ? server.getResourcePresentation()
                : new ResourcePresentation("Resource", List.of());
    }

    private static JsonObject presentationJson(IOServer server, ResourcePresentation presentation) {
        JsonObject result = new JsonObject();
        result.addProperty("resource_name_label", presentation.resourceNameLabel());
        JsonArray properties = new JsonArray();
        for (ResourcePropertyDescriptor descriptor : presentation.resourceProperties()) {
            JsonObject property = new JsonObject();
            property.addProperty("key", descriptor.key());
            property.addProperty("display_name", descriptor.displayName());
            property.addProperty("used_for_matching", descriptor.usedForMatching());
            properties.add(property);
        }
        result.add("resource_properties", properties);
        JsonArray identityKeys = new JsonArray();
        if (server.supportsResourceIdentity()) {
            for (String key : server.getResourceIdentityPropertyKeys()) {
                identityKeys.add(key);
            }
        }
        result.add("identity_property_keys", identityKeys);
        return result;
    }

    private static JsonObject strategyJson(ResolvedConnection resolved) {
        JsonObject strategy = new JsonObject();
        strategy.addProperty("default_id", resolved.defaultStrategy().id());
        JsonArray options = new JsonArray();
        for (DittoeDiscoveryRepository.RegisteredStrategy option : resolved.strategies()) {
            JsonObject optionJson = new JsonObject();
            optionJson.addProperty("id", option.id());
            optionJson.addProperty("name", option.name());
            options.add(optionJson);
        }
        strategy.add("options", options);
        return strategy;
    }

    private static JsonElement targetDefinitionJson(
            IOServer server,
            Role role,
            Class<?> strategyClass) {
        if (role != Role.TARGET || !WriteStrategy.class.isAssignableFrom(strategyClass)) {
            return com.google.gson.JsonNull.INSTANCE;
        }
        Optional<NewTargetDefinition> definition = server.getNewTargetDefinition(
                strategyClass.asSubclass(WriteStrategy.class));
        if (definition.isEmpty()) {
            return com.google.gson.JsonNull.INSTANCE;
        }
        JsonObject result = new JsonObject();
        result.addProperty("resource_name_label", definition.get().resourceNameLabel());
        if (definition.get().resourceNameRules() != null) {
            result.add("resource_name_rules", nameRulesJson(definition.get().resourceNameRules()));
        }
        if (definition.get().fieldNameRules() != null) {
            JsonObject fieldRules = new JsonObject();
            fieldRules.addProperty("allowed_character_pattern", definition.get().fieldNameRules().allowedCharacterPattern());
            result.add("field_name_rules", fieldRules);
        }
        JsonArray requiredProperties = new JsonArray();
        for (TargetPropertyDescriptor descriptor : definition.get().requiredProperties()) {
            JsonObject property = new JsonObject();
            property.addProperty("key", descriptor.key());
            property.addProperty("display_name", descriptor.displayName());
            property.addProperty("input_type", descriptor.inputType().name());
            property.addProperty("required", descriptor.required());
            if (descriptor.inputType() == com.everyarrow.dittoe.io.TargetPropertyInputType.SELECT) {
                JsonArray options = new JsonArray();
                for (String option : ((com.everyarrow.dittoe.io.NewTargetDefinitionProvider) server)
                        .discoverTargetPropertyOptions(descriptor.key())) {
                    options.add(option);
                }
                property.add("options", options);
            }
            if (descriptor.nameRules() != null) {
                property.add("name_rules", nameRulesJson(descriptor.nameRules()));
            }
            requiredProperties.add(property);
        }
        result.add("required_properties", requiredProperties);
        if (definition.get().creation() != null) {
            var descriptor = definition.get().creation();
            JsonObject creation = new JsonObject();
            creation.addProperty("policy_property", descriptor.policyProperty());
            creation.addProperty("resource_property", descriptor.resourceProperty());
            JsonArray settings = new JsonArray();
            for (TargetPropertyDescriptor setting : descriptor.requiredProperties()) {
                JsonObject property = new JsonObject();
                property.addProperty("key", setting.key());
                property.addProperty("display_name", setting.displayName());
                property.addProperty("input_type", setting.inputType().name());
                property.addProperty("required", setting.required());
                if (setting.nameRules() != null) { property.add("name_rules", nameRulesJson(setting.nameRules())); }
                if (setting.inputType() == com.everyarrow.dittoe.io.TargetPropertyInputType.SELECT) {
                    JsonArray options = new JsonArray();
                    for (String option : ((com.everyarrow.dittoe.io.NewTargetDefinitionProvider) server)
                            .discoverTargetPropertyOptions(setting.key())) { options.add(option); }
                    property.add("options", options);
                }
                settings.add(property);
            }
            creation.add("required_properties", settings);
            result.add("creation", creation);
        }
        return result;
    }

    private static JsonObject nameRulesJson(com.everyarrow.dittoe.io.ObjectNameRules rules) {
        JsonObject result = new JsonObject();
        result.addProperty("min_length", rules.minLength());
        result.addProperty("max_length", rules.maxLength());
        result.addProperty("allowed_characters", rules.allowedCharacters());
        result.addProperty("message", rules.message());
        return result;
    }

    private static JsonObject resourceReferenceJson(
            DittoeDiscoveryRepository.SavedConnection connection,
            QualifiedResourceIdentity identity) {
        JsonObject reference = new JsonObject();
        reference.addProperty("customer_server_id", connection.customerServerId());
        reference.addProperty("resource_name", identity.resourceName());
        JsonObject identityProperties = new JsonObject();
        identity.identityProperties().forEach(identityProperties::addProperty);
        reference.add("identity_properties", identityProperties);
        return reference;
    }

    <T> T withConnector(
            DittoeDiscoveryRepository.SavedConnection connection,
            Role role,
            ConnectorOperation<T> operation) {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(connectorClassLoader);
        try (IOServer server = connectorFactory.open(connection, role)) {
            long initStarted = System.nanoTime();
            try {
                server.init();
            } finally {
                LOG.info("DITTOE connector initialization connector={} role={} durationMs={}",
                        server.getClass().getSimpleName(), role, (System.nanoTime() - initStarted) / 1_000_000);
            }
            if (role == Role.SOURCE) {
                requireCapability(server.supportsRead(), "source discovery");
            } else {
                requireCapability(server.supportsWrite(), "target discovery");
            }
            return operation.apply(server);
        } catch (DittoeDiscoveryException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new DittoeDiscoveryException(
                    "DISCOVERY_FAILED",
                    "Connector discovery failed for the saved connection.",
                    exception);
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private static IOServer openConnector(
            DittoeDiscoveryRepository.SavedConnection connection,
            Role role) {
        JsonObject serverJson = new JsonObject();
        serverJson.addProperty("id", connection.customerServerId());
        serverJson.addProperty("name", connection.name());
        serverJson.addProperty("type", connection.fadsType());
        JsonObject details = connection.connectionProperties().deepCopy();
        details.addProperty(
                connection.fadsType().toLowerCase(Locale.ROOT) + "Type",
                connectorTypeName(connection.connectorName()));
        serverJson.add("connectionDetails", details);
        serverJson.add("additionalProperties", new JsonObject());
        return PipelineMetadataUtils.deserializeServer(serverJson, null, role == Role.SOURCE);
    }

    private static String connectorTypeName(String connectorName) {
        String normalized = connectorName == null ? "" : connectorName.replaceAll("[^A-Za-z0-9]", "");
        return normalized.endsWith("Server") ? normalized : normalized + "Server";
    }

    private static RequestContext requestContext(JsonObject request, int customerServerId) {
        requireContractVersion(request);
        String customerId = requiredUuid(request, "customer_id");
        String projectId = requiredUuid(request, "project_id");
        String roleText = requiredString(request, "role");
        Role role;
        try {
            role = Role.valueOf(roleText);
        } catch (IllegalArgumentException exception) {
            throw failure("INVALID_STRATEGY_ROLE", "role must be SOURCE or TARGET.");
        }
        return new RequestContext(customerId, projectId, customerServerId, role);
    }

    private static void requireContractVersion(JsonObject request) {
        int version = requiredInt(request, "contract_version");
        if (version != CONTRACT_VERSION) {
            throw failure("DISCOVERY_CONTRACT_UNSUPPORTED",
                    "Unsupported DITTOE discovery contract version.");
        }
    }

    private static void validateRequestKeys(JsonObject request, Set<String> allowedKeys) {
        if (request == null) {
            throw failure("INVALID_REQUEST", "Request body is required.");
        }
        for (String key : request.keySet()) {
            if (!allowedKeys.contains(key)) {
                throw failure("INVALID_REQUEST", "The request contains an unsupported property.");
            }
        }
    }

    private static void validateExactKeys(JsonObject object, Set<String> keys, String propertyName) {
        if (!object.keySet().equals(keys)) {
            throw failure("INVALID_RESOURCE_REFERENCE",
                    propertyName + " must contain exactly the required properties.");
        }
    }

    private static Set<String> requestKeys(String... keys) {
        Set<String> result = new LinkedHashSet<>(SCOPE_KEYS);
        result.addAll(List.of(keys));
        return Set.copyOf(result);
    }

    private static String requiredString(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()
                || !object.get(key).isJsonPrimitive()
                || !object.get(key).getAsJsonPrimitive().isString()) {
            throw failure("INVALID_REQUEST", "Missing required property: " + key);
        }
        String value = object.get(key).getAsString();
        if (value == null || value.isBlank()) {
            throw failure("INVALID_REQUEST", "Missing required property: " + key);
        }
        return value;
    }

    private static int requiredInt(JsonObject object, String key) {
        try {
            if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
                throw new NumberFormatException();
            }
            return object.get(key).getAsInt();
        } catch (RuntimeException exception) {
            throw failure("INVALID_REQUEST", "Missing or invalid integer property: " + key);
        }
    }

    private static int requiredPositiveInt(JsonObject object, String key) {
        int value = requiredInt(object, key);
        if (value <= 0) {
            throw failure("INVALID_REQUEST", "Property must be a positive integer: " + key);
        }
        return value;
    }

    private static String requiredUuid(JsonObject object, String key) {
        String value = requiredString(object, key);
        try {
            UUID.fromString(value);
            return value;
        } catch (IllegalArgumentException exception) {
            throw failure("INVALID_REQUEST", "Missing or invalid UUID property: " + key);
        }
    }

    private static JsonObject requiredObject(JsonObject object, String key) {
        if (object == null || !object.has(key) || !object.get(key).isJsonObject()) {
            throw failure("INVALID_REQUEST", "Missing or invalid object property: " + key);
        }
        return object.getAsJsonObject(key);
    }

    private static Map<String, String> stringMap(JsonObject object, String propertyName) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isJsonNull()
                    || !entry.getValue().isJsonPrimitive()
                    || !entry.getValue().getAsJsonPrimitive().isString()) {
                throw failure("INVALID_RESOURCE_REFERENCE",
                        propertyName + " values must be strings.");
            }
            values.put(entry.getKey(), entry.getValue().getAsString());
        }
        return values;
    }

    private static void requireCapability(boolean supported, String capability) {
        if (!supported) {
            throw failure("UNSUPPORTED_CAPABILITY",
                    "The connector does not support " + capability + ".");
        }
    }

    private static DittoeDiscoveryException failure(String code, String message) {
        return new DittoeDiscoveryException(code, message);
    }

    public enum Role {
        SOURCE("read"),
        TARGET("write");

        private final String registryType;

        Role(String registryType) {
            this.registryType = registryType;
        }

        String registryType() {
            return registryType;
        }
    }

    @FunctionalInterface
    interface ConnectorFactory {
        IOServer open(DittoeDiscoveryRepository.SavedConnection connection, Role role);
    }

    @FunctionalInterface
    interface ConnectorOperation<T> {
        T apply(IOServer server) throws Exception;
    }

    private record RequestContext(
            String customerId,
            String projectId,
            int customerServerId,
            Role role) {
    }

    record ResolvedConnection(
            DittoeDiscoveryRepository.SavedConnection connection,
            List<DittoeDiscoveryRepository.RegisteredStrategy> strategies,
            DittoeDiscoveryRepository.RegisteredStrategy defaultStrategy,
            DittoeDiscoveryRepository.RegisteredStrategy selectedStrategy,
            Class<?> selectedStrategyClass) {
    }
}
