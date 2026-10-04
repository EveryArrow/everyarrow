package com.everyarrow.eventengine.plugins.foundry.processors;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.utility.metadata.PipelineMetadataUtils;
import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryActiveRegistryPolicy;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryArtifactRepository;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryGenerationRepository;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundrySurfaceRegistryRepository;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundrySurfaceStatusRepository;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryDbScanner;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryApiKeyPolicy;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionPolicy;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryDatabaseConnections;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryDataModelMaterializer;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryJsonServiceRegistryWriter;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryPostgresHelper;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryPostmanCollectionGenerator;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryRequestScope;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryRequestSchemas;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundrySqlFunctionGenerator;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableConfiguration;
import com.everyarrow.eventengine.plugins.foundry.domain.ServerHelper;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableSelection.SelectedTable;
import com.everyarrow.eventengine.plugins.foundry.model.FoundryEventType;
import com.everyarrow.eventengine.plugins.foundry.model.FoundryOrderProjectInput;
import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.json.JsonUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

public class FoundryEventHandler extends BaseProcessor {
    private static final Logger logger = LoggerFactory.getLogger(FoundryEventHandler.class);
    private static final String ACTIVE_ROUTE_PREFIX = "/foundry/generated";
    private final FoundryPostgresHelper postgresHelper = new FoundryPostgresHelper();
    private final FoundryArtifactRepository artifactRepository = new FoundryArtifactRepository();

    public FoundryEventHandler(Engine engine) {
        super(engine);
    }

    public int rehydrateActiveRegistries() throws Exception {
        if (engine == null || engine.getPluginManager() == null) {
            return 0;
        }

        List<FoundrySurfaceRegistryRepository.StoredRegistry> registries;
        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            registries = new FoundrySurfaceRegistryRepository().activeRegistries(conn);
        }
        List<String> failures = new ArrayList<>();
        int restored = 0;
        for (FoundrySurfaceRegistryRepository.StoredRegistry registry : registries) {
            try {
                publishActiveRegistry(
                        registry.projectId(), registry.surfaceId(),
                        registry.projectName(),
                        registryDatabaseName(registry.content()),
                        registry.content());
                restored++;
            } catch (Exception failure) {
                Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                failures.add(registry.projectId() + "/" + registry.surfaceId() + ": " + cause.getClass().getSimpleName()
                        + (cause.getMessage() == null ? "" : " - " + cause.getMessage()));
            }
        }
        if (!failures.isEmpty()) {
            throw new IllegalStateException(
                    "Failed to restore " + failures.size() + " Foundry surface registries: "
                            + String.join("; ", failures));
        }
        return restored;
    }

    private String registryDatabaseName(String registryJson) {
        JsonArray entries = JsonParser.parseString(registryJson).getAsJsonArray();
        if (entries.isEmpty()) {
            throw new IllegalStateException("Stored Foundry service registry is empty");
        }
        return getRequiredString(entries.get(0).getAsJsonObject(), "database");
    }

    public JsonObject execute(ServiceCall parentCall) throws Exception {
        return executeDispatch(safeParentCall(parentCall, "foundry_event_dispatch"));
    }

    @Override
    public JsonObject execute(JsonObject params, String type, String source) throws Exception {
        return executeDispatch(newServiceCall(params, type, source));
    }

    private JsonObject executeDispatch(ServiceCall parentCall) throws Exception {
        JsonObject params = parentCall.getParams();
        String type = parentCall.getType();
        params = params == null ? new JsonObject() : params;
        FoundryRequestScope requestScope = FoundryRequestScope.from(params);

        // Unwrap legacy /event dispatch format: { "type": "...", "params": { ... } }
        if (params.has("type") && params.has("params") && params.get("params").isJsonObject()) {
            type = params.get("type").getAsString();
            params = params.get("params").getAsJsonObject();
        }
        type = requireAllowedEventType(type);
        params = requestScope.applyTo(params);
        params = applyResolvedSecurityScope(params);

        ServiceCall serviceCall = newServiceCall(parentCall, params, type);

        try {
            Object data = trackProcessor(serviceCall, trackedCall -> switch (FoundryEventType.valueOf(trackedCall.getType())) {
                case create_foundry_project -> createProject(trackedCall);
                case rename_foundry_surface -> com.everyarrow.eventengine.plugins.foundry.domain.FoundrySurfaceRename.execute(trackedCall.getParams());
                case create_foundry_project_from_order -> createProjectFromOrder(trackedCall);
                case delete_foundry_project -> deleteProject(trackedCall);
                case delete_foundry_surface -> deleteSurface(trackedCall);
                case generate_foundry_api -> generateApi(trackedCall);
                case update_foundry_project_endpoint -> updateProjectEndpoint(trackedCall);
                case test_connection -> testConnection(trackedCall);
                case create_customer_server -> {
                    ServerHelper.encryptCustomerServer(trackedCall);
                    yield requireDatabaseSuccess(postgresHelper.processCustomerServer(trackedCall));
                }
                case update_customer_server -> {
                    preserveExistingProtectedConnectionFields(trackedCall);
                    ServerHelper.encryptCustomerServer(trackedCall);
                    yield requireDatabaseSuccess(postgresHelper.processCustomerServer(trackedCall));
                }
                case delete_customer_server ->
                        requireDatabaseSuccess(postgresHelper.processCustomerServer(trackedCall));
                case api_key_create -> createApiKey(trackedCall);
                case api_key_delete -> deleteApiKey(trackedCall);
            });

            JsonObject response = new JsonObject();
            if (data instanceof JsonObject obj) {
                response = obj;
            } else if (data instanceof JsonArray arr) {
                response.add("data", arr);
            } else if (data instanceof String str) {
                try {
                    JsonElement el = com.google.gson.JsonParser.parseString(str);
                    if (el.isJsonArray()) {
                        response.add("data", el.getAsJsonArray());
                    } else if (el.isJsonObject()) {
                        response = el.getAsJsonObject();
                    } else {
                        response.addProperty("data", str);
                    }
                } catch (Exception e) {
                    response.addProperty("data", str);
                }
            }
            response.addProperty("success", true);
            response.addProperty("message", "Handled by EveryArrow Foundry Plugin");
            return response;

        } catch (SecurityAccessDeniedException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Error handling service call: {}", serviceCall.getType(), e);
            throw e;
        }
    }

    private String requireAllowedEventType(String type) {
        if (type == null || type.isBlank() || type.contains(".")) {
            throw disallowedEventType(type);
        }
        if (Arrays.stream(FoundryEventType.values()).noneMatch(t -> t.name().equals(type))) {
            throw disallowedEventType(type);
        }
        return type;
    }

    private String requireDatabaseSuccess(String resultJson) throws SQLException {
        JsonElement parsed = JsonParser.parseString(resultJson);
        if (parsed.isJsonObject()) {
            JsonObject result = parsed.getAsJsonObject();
            if (result.has("status")
                    && "error".equalsIgnoreCase(result.get("status").getAsString())) {
                String message = result.has("message")
                        ? result.get("message").getAsString()
                        : "Database operation failed";
                throw new SQLException(message);
            }
        }
        return resultJson;
    }

    private SecurityAccessDeniedException disallowedEventType(String type) {
        return new SecurityAccessDeniedException("Foundry event dispatch type is not allowed: " + safeDispatchType(type));
    }

    private String safeDispatchType(String type) {
        return type == null || type.isBlank() ? "unknown" : type.trim();
    }

    private JsonObject createProjectFromOrder(ServiceCall serviceCall) throws Exception {
        requireAuthenticatedPrincipal(serviceCall);
        JsonObject request = serviceCall.getParams();
        String submissionId = requireStringParam(serviceCall, "submission_id");
        String customerId = requireStringParam(serviceCall, "customer_id");

        JsonObject existing = findProjectForOrder(submissionId, customerId);
        if (existing != null) {
            existing.addProperty("already_exists", true);
            return existing;
        }

        JsonObject fulfillmentParams = new JsonObject();
        fulfillmentParams.addProperty("submission_id", submissionId);
        fulfillmentParams.addProperty("customer_id", customerId);
        JsonObject fulfillmentPackage = executeInternal(
                serviceCall,
                "marketing.site.get_fulfillment_package",
                fulfillmentParams);
        FoundryOrderProjectInput orderInput = FoundryOrderProjectInput.from(fulfillmentPackage);
        if (!customerId.equals(orderInput.customerId())) {
            throw new SecurityAccessDeniedException("The Order fulfillment customer does not match the authenticated customer.");
        }

        String projectName = optionalStringParam(serviceCall, "project_name");
        if (projectName == null) {
            projectName = "Order " + submissionId.substring(0, 8);
        }
        String surfaceName = optionalStringParam(serviceCall, "surface_name");
        if (surfaceName == null || surfaceName.isBlank()) {
            throw new IllegalArgumentException("Missing required parameter: surface_name");
        }

        JsonObject validationParams = new JsonObject();
        validationParams.addProperty("dialect", orderInput.dialect());
        validationParams.addProperty("ddl_text", orderInput.ddlText());
        JsonObject validation = executeConsoleDispatch(
                serviceCall,
                "console_query_dispatch",
                "validate_model_ddl",
                validationParams);
        if (!validation.has("success") || !validation.get("success").getAsBoolean()) {
            String message = validation.has("validation_error")
                    ? validation.get("validation_error").getAsString()
                    : "The saved Order model did not pass server-side validation.";
            throw new IllegalArgumentException(message);
        }

        JsonObject modelParams = new JsonObject();
        modelParams.addProperty("customer_id", customerId);
        modelParams.addProperty("name", projectName + " model");
        modelParams.addProperty("description", "Immutable model created from EveryArrow Order " + submissionId);
        modelParams.addProperty("dialect", orderInput.dialect());
        modelParams.addProperty("ddl_text", orderInput.ddlText());
        modelParams.add("field_metadata", validation.getAsJsonArray("field_metadata").deepCopy());
        modelParams.add("model_definition", validation.getAsJsonObject("model_definition").deepCopy());
        modelParams.addProperty("validation_status", "valid");
        JsonObject model = executeConsoleDispatch(
                serviceCall,
                "console_event_dispatch",
                "create_model",
                modelParams);
        String modelId = requiredResponseString(model, "id", "Model creation did not return an id.");

        JsonObject projectParams = orderInput.toProjectParams(modelId, projectName);
        projectParams.addProperty("surface_name", surfaceName);
        ServiceCall projectCall = newServiceCall(serviceCall, projectParams, "create_foundry_project");
        JsonObject project = createProject(projectCall);
        project.addProperty("source_submission_id", submissionId);
        project.addProperty("source_package_sha256", orderInput.packageSha256());

        boolean generate = !request.has("generate")
                || request.get("generate").isJsonNull()
                || request.get("generate").getAsBoolean();
        if (generate && !project.has("already_exists")) {
            JsonObject generationParams = new JsonObject();
            generationParams.addProperty("project_id", project.get("id").getAsString());
            generationParams.addProperty("surface_id", project.get("surface_id").getAsString());
            generationParams.addProperty("customer_id", customerId);
            JsonObject generation = generateApi(
                    newServiceCall(serviceCall, generationParams, "generate_foundry_api"));
            project.add("generation", generation);
        }
        return project;
    }

    private JsonObject createProject(ServiceCall serviceCall) throws SQLException {
        JsonObject params = serviceCall.getParams();
        String customerId = params.get("customer_id").getAsString();
        ProjectIdentity projectIdentity = projectIdentity(optionalStringParam(serviceCall, "project_id"));
        String projectId = projectIdentity.projectId();
        String surfaceId = UUID.randomUUID().toString();
        String surfaceName = optionalStringParam(serviceCall, "surface_name");
        if (surfaceName == null || surfaceName.isBlank()) {
            throw new IllegalArgumentException("Missing required parameter: surface_name");
        }
        String projectName = optionalStringParam(serviceCall, "project_name");
        if (projectIdentity.createsRoot() && projectName == null) {
            throw new IllegalArgumentException("Missing required parameter: project_name");
        }
        Integer customerServerId = params.has("customer_server_id") && !params.get("customer_server_id").isJsonNull()
                ? params.get("customer_server_id").getAsInt()
                : null;
        String modelId = params.has("model_id") && !params.get("model_id").isJsonNull()
                ? params.get("model_id").getAsString()
                : null;
        String schema = params.has("schema") && !params.get("schema").isJsonNull()
                ? params.get("schema").getAsString()
                : null;

        JsonArray selectedTables = params.has("selected_tables")
                ? params.get("selected_tables").getAsJsonArray() : new JsonArray();
        JsonObject tableFunctions = params.has("table_functions")
                ? params.get("table_functions").getAsJsonObject() : new JsonObject();
        FoundryTableConfiguration.parse(tableFunctions);
        String sourceSubmissionId = optionalStringParam(serviceCall, "source_submission_id");
        String sourcePackageSha256 = optionalStringParam(serviceCall, "source_package_sha256");
        JsonArray pipelineDefinitions = params.has("pipeline_definitions")
                && params.get("pipeline_definitions").isJsonArray()
                ? params.getAsJsonArray("pipeline_definitions") : new JsonArray();
        JsonObject deploymentSelection = params.has("deployment_selection")
                && params.get("deployment_selection").isJsonObject()
                ? params.getAsJsonObject("deployment_selection") : new JsonObject();

        if (modelId != null) {
            JsonObject model = getModel(modelId, customerId);
            if (schema == null || schema.isBlank()) {
                schema = "fdm_" + surfaceId.replace("-", "");
            }
            if (!FoundryDataModelMaterializer.isValidIdentifier(schema)) {
                throw new SQLException("Invalid schema name '" + schema
                        + "'. Use at most 63 letters, numbers, or underscores and start with a letter or underscore.");
            }
            if (selectedTables.isEmpty()) {
                JsonArray modelTables = model.getAsJsonObject("model_definition").getAsJsonArray("tables");
                for (JsonElement table : modelTables) {
                    selectedTables.add(table.getAsJsonObject().get("name").getAsString());
                }
            }
        }
        requireExplicitConnectionTableSelection(modelId, selectedTables);
        if (customerServerId == null) {
            throw new SQLException("customer_server_id is required as the Foundry deployment database");
        }

        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            conn.setAutoCommit(false);
            if (!projectIdentity.createsRoot()) {
                requireAvailablePlatformProject(conn, projectId, customerId);
            }
            com.everyarrow.eventengine.plugins.foundry.domain.FoundryRouteNames.validate(
                    conn, projectId, null, projectIdentity.createsRoot() ? projectName : null, surfaceName);
            com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.validate(
                    conn, projectId, customerId, customerServerId, modelId, schema, selectedTables);
            try (PreparedStatement ps = conn.prepareStatement("""
                     WITH owned_server AS (
                         SELECT cs.id
                         FROM connector.customer_server cs
                         JOIN connector.supported_servers ss
                           ON ss.id = cs.supported_server_id
                         WHERE cs.id = ?::integer
                           AND cs.customer_id = ?::uuid
                           AND ss.type = 'Database'
                     ),
                     existing_project AS (
                         SELECT p.id, p.customer_id, p.name, p.created_at, p.updated_at
                         FROM event_manager.project p
                         WHERE NOT ?::boolean
                           AND p.id = ?::uuid
                           AND p.customer_id = ?::uuid
                           AND p.status = 'ACTIVE'
                     ),
                     created_project AS (
                         INSERT INTO event_manager.project
                             (id, customer_id, name, status, created_at, updated_at)
                         SELECT ?::uuid, ?::uuid, ?, 'ACTIVE', now(), now()
                         FROM owned_server
                         WHERE ?::boolean
                         RETURNING id, customer_id, name, created_at, updated_at
                     ),
                     target_project AS (
                         SELECT * FROM existing_project
                         UNION ALL
                         SELECT * FROM created_project
                     ),
                     created_profile AS (
                         INSERT INTO event_manager.foundry_project_profile
                             (project_id, surface_id, name, customer_server_id, model_id, schema_name,
                              selected_tables, table_functions, generation_status,
                              created_at, updated_at, description)
                         SELECT target_project.id, ?::uuid, ?, owned_server.id, ?::uuid, ?, ?::jsonb,
                                ?::jsonb, 'created', now(), now(), ?
                         FROM target_project
                         CROSS JOIN owned_server
                         RETURNING *

                     )
                     SELECT jsonb_build_object(
                         'id', target_project.id,
                         'customer_id', target_project.customer_id,
                         'surface_id', created_profile.surface_id,
                         'surface_name', created_profile.name,
                         'description', created_profile.description,
                         'name', target_project.name,
                         'customer_server_id', created_profile.customer_server_id,
                         'model_id', created_profile.model_id,
                         'schema_name', created_profile.schema_name,
                         'selected_tables', created_profile.selected_tables,
                         'table_functions', created_profile.table_functions,
                         'status', created_profile.generation_status,
                         'created_at', target_project.created_at
                     )
                     FROM target_project
                     JOIN created_profile ON created_profile.project_id = target_project.id
                     """)) {
                ps.setInt(1, customerServerId);
                ps.setString(2, customerId);
                ps.setBoolean(3, projectIdentity.createsRoot());
                ps.setString(4, projectId);
                ps.setString(5, customerId);
                ps.setString(6, projectId);
                ps.setString(7, customerId);
                ps.setString(8, projectName);
                ps.setBoolean(9, projectIdentity.createsRoot());
                ps.setString(10, surfaceId);
                ps.setString(11, surfaceName);
                ps.setString(12, modelId);
                ps.setString(13, schema);
                ps.setString(14, selectedTables.toString());
                ps.setString(15, tableFunctions.toString());
                ps.setString(16, java.util.Objects.toString(optionalStringParam(serviceCall, "description"), "").trim());

                ResultSet rs = ps.executeQuery();
                if (!rs.next()) {
                    throw new SQLException(projectIdentity.createsRoot()
                            ? "Failed to create project for an owned database connection"
                            : "Failed to configure Foundry for project " + projectId
                            + " using an owned database connection");
                }
                JsonObject created = JsonUtils.getGson().fromJson(rs.getString(1), JsonObject.class);
                if (sourceSubmissionId != null) {
                    insertOrderSource(
                            conn,
                            sourceSubmissionId,
                            projectId,
                            customerId,
                            sourcePackageSha256,
                            pipelineDefinitions,
                            deploymentSelection);
                    created.addProperty("source_submission_id", sourceSubmissionId);
                    created.addProperty("source_package_sha256", sourcePackageSha256);
                }
                conn.commit();
                return created;
            } catch (SQLException failure) {
                conn.rollback();
                if (sourceSubmissionId != null && "23505".equals(failure.getSQLState())) {
                    JsonObject existing = findProjectForOrder(sourceSubmissionId, customerId);
                    if (existing != null) {
                        existing.addProperty("already_exists", true);
                        return existing;
                    }
                }
                throw failure;
            }
        }
    }

    static ProjectIdentity projectIdentity(String requestedProjectId) {
        if (requestedProjectId != null && !requestedProjectId.isBlank()) {
            return new ProjectIdentity(requestedProjectId.trim(), false);
        }
        return new ProjectIdentity(UUID.randomUUID().toString(), true);
    }

    private void requireAvailablePlatformProject(Connection connection, String projectId, String customerId) throws SQLException {
        try (var project = connection.prepareStatement("SELECT id FROM event_manager.project WHERE id=?::uuid AND customer_id=?::uuid AND status='ACTIVE'")) {
            project.setString(1, projectId);
            project.setString(2, customerId);
            try (var rows = project.executeQuery()) {
                if (!rows.next()) throw new SQLException("Active project not found for customer: " + projectId);
            }
        }
    }
    record ProjectIdentity(String projectId, boolean createsRoot) {
    }

    private JsonObject executeConsoleDispatch(ServiceCall parentCall,
                                              String dispatcherType,
                                              String operationType,
                                              JsonObject operationParams) throws Exception {
        JsonObject envelope = new JsonObject();
        envelope.addProperty("type", operationType);
        envelope.add("params", operationParams);
        JsonObject result = executeInternal(parentCall, dispatcherType, envelope);
        if (result.has("success")
                && result.get("success").isJsonPrimitive()
                && !result.get("success").getAsBoolean()) {
            String message = result.has("message")
                    ? result.get("message").getAsString()
                    : "Internal Console operation failed: " + operationType;
            throw new IllegalStateException(message);
        }
        return result;
    }

    private JsonObject executeInternal(ServiceCall parentCall,
                                       String serviceType,
                                       JsonObject params) throws Exception {
        if (engine == null) {
            throw new IllegalStateException("Foundry requires an active Event Manager engine.");
        }
        ServiceCall childCall = newServiceCall(parentCall, params, serviceType);
        JsonElement body = engine.execute(childCall).getBody();
        if (body == null || body.isJsonNull()) {
            throw new IllegalStateException("Internal service returned no response: " + serviceType);
        }
        if (!body.isJsonObject()) {
            throw new IllegalStateException("Internal service returned an invalid response: " + serviceType);
        }
        JsonObject object = body.getAsJsonObject();
        if (object.has("body") && object.get("body").isJsonObject()) {
            object = object.getAsJsonObject("body");
        }
        if (object.keySet().size() == 1 && object.has("data") && object.get("data").isJsonObject()) {
            object = object.getAsJsonObject("data");
        }
        return object;
    }

    private String requiredResponseString(JsonObject response, String key, String message) {
        if (response == null
                || !response.has(key)
                || response.get(key).isJsonNull()
                || !response.get(key).isJsonPrimitive()
                || response.get(key).getAsString().isBlank()) {
            throw new IllegalStateException(message);
        }
        return response.get(key).getAsString();
    }

    private void insertOrderSource(Connection connection,
                                   String submissionId,
                                   String projectId,
                                   String customerId,
                                   String packageSha256,
                                   JsonArray pipelineDefinitions,
                                   JsonObject deploymentSelection) throws SQLException {
        if (packageSha256 == null || !packageSha256.matches("[0-9a-f]{64}")) {
            throw new SQLException("A valid source package fingerprint is required for an order-backed project.");
        }
        try (PreparedStatement sourcePs = connection.prepareStatement("""
                INSERT INTO event_manager.project_order_source
                    (submission_id, project_id, customer_id, package_sha256,
                     pipeline_definitions, deployment_selection, created_at, updated_at)
                VALUES (?::uuid, ?::uuid, ?::uuid, ?, ?::jsonb, ?::jsonb, now(), now())
                """)) {
            sourcePs.setString(1, submissionId);
            sourcePs.setString(2, projectId);
            sourcePs.setString(3, customerId);
            sourcePs.setString(4, packageSha256);
            sourcePs.setString(5, pipelineDefinitions.toString());
            sourcePs.setString(6, deploymentSelection.toString());
            sourcePs.executeUpdate();
        }
    }

    private JsonObject findProjectForOrder(String submissionId, String customerId) throws SQLException {
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT jsonb_build_object(
                         'id', p.id,
                         'customer_id', p.customer_id,
                         'name', p.name,
                         'customer_server_id', fp.customer_server_id,
                         'model_id', fp.model_id,
                         'schema_name', fp.schema_name,
                         'selected_tables', fp.selected_tables,
                         'table_functions', fp.table_functions,
                         'surface_id', fp.surface_id,
                         'status', fp.generation_status,
                         'status_detail', fp.generation_status_detail,
                         'created_at', p.created_at,
                         'source_submission_id', source.submission_id,
                         'source_package_sha256', source.package_sha256,
                         'pipeline_definitions', source.pipeline_definitions,
                         'deployment_selection', source.deployment_selection
                     )
                     FROM event_manager.project_order_source source
                     JOIN event_manager.project p ON p.id = source.project_id
                     JOIN event_manager.foundry_project_profile fp ON fp.project_id = p.id
                     WHERE source.submission_id = ?::uuid
                       AND source.customer_id = ?::uuid
                       AND p.customer_id = ?::uuid
                       AND p.status = 'ACTIVE'
                     """)) {
            ps.setString(1, submissionId);
            ps.setString(2, customerId);
            ps.setString(3, customerId);
            ResultSet rs = ps.executeQuery();
            return rs.next()
                    ? JsonUtils.getGson().fromJson(rs.getString(1), JsonObject.class)
                    : null;
        }
    }

    private JsonObject deleteSurface(ServiceCall serviceCall) throws Exception {
        requireAuthenticatedPrincipal(serviceCall);
        String projectId = UUID.fromString(requireStringParam(serviceCall, "project_id")).toString();
        String surfaceId = UUID.fromString(requireStringParam(serviceCall, "surface_id")).toString();
        String customerId = requireStringParam(serviceCall, "customer_id");
        Path registry = engine == null || engine.getPluginManager() == null ? null
                : FoundryActiveRegistryPolicy.resolveRegistryPath(resolveActivePluginDirectory(projectId),
                    "service_registry_" + surfaceId + ".json");
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            com.everyarrow.eventengine.plugins.foundry.domain.FoundrySurfaceDeletion.delete(
                    connection, customerId, projectId, surfaceId, registry, this::reloadRuntimeRegistry);
        }
        JsonObject result = new JsonObject();
        result.addProperty("deleted", true);
        result.addProperty("project_id", projectId);
        result.addProperty("surface_id", surfaceId);
        return result;
    }

    private JsonObject deleteProject(ServiceCall serviceCall) throws SQLException {
        requireAuthenticatedPrincipal(serviceCall);
        JsonObject params = serviceCall.getParams();
        String projectId = params.get("id").getAsString();
        String customerId = params.get("customer_id").getAsString();
        String principalId = optionalStringParam(serviceCall, "principal_id");

        String archivedAt;
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     UPDATE event_manager.project
                     SET status = 'ARCHIVED',
                         archived_at = COALESCE(archived_at, now()),
                         archived_by_principal_id = COALESCE(archived_by_principal_id, ?::uuid),
                         updated_at = now()
                     WHERE id = ?::uuid
                       AND customer_id = ?::uuid
                     RETURNING archived_at::text
                     """)) {
            ps.setString(1, principalId);
            ps.setString(2, projectId);
            ps.setString(3, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Project not found: " + projectId);
                }
                archivedAt = rs.getString(1);
            }
        }

        try {
            removeActivePlugin(projectId);
        } catch (Exception e) {
            logger.warn("Project {} was archived, but its runtime registry cleanup failed: {}",
                    projectId, e.getMessage());
        }

        JsonObject result = new JsonObject();
        result.addProperty("archived", true);
        result.addProperty("deleted", false);
        result.addProperty("project_id", projectId);
        result.addProperty("archived_at", archivedAt);
        return result;
    }

    private JsonObject generateApi(ServiceCall serviceCall) throws Exception {
        requireAuthenticatedPrincipal(serviceCall);
        JsonObject params = serviceCall.getParams();
        String projectId = params.get("project_id").getAsString();
        String customerId = params.get("customer_id").getAsString();

        JsonObject projectInfo = getProjectWithServer(projectId, customerId, params.has("surface_id") ? params.get("surface_id").getAsString() : null);
        String projectName = projectInfo.get("name").getAsString();
        String surfaceId = projectInfo.get("surface_id").getAsString();
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            connection.setAutoCommit(false);
            com.everyarrow.eventengine.plugins.foundry.domain.FoundryRouteNames.validateCurrent(connection, projectId, surfaceId);
            com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.validateExisting(
                    connection, projectId, customerId, surfaceId);
            connection.rollback();
        }
        String modelId = projectInfo.has("model_id") && !projectInfo.get("model_id").isJsonNull()
                ? projectInfo.get("model_id").getAsString()
                : null;
        JsonObject connectionDetails = projectInfo.has("connection_details")
                && projectInfo.get("connection_details").isJsonObject()
                ? projectInfo.getAsJsonObject("connection_details")
                : null;
        String schemaName = projectInfo.has("schema_name") && !projectInfo.get("schema_name").isJsonNull()
                ? projectInfo.get("schema_name").getAsString() : null;
        JsonArray selectedTables = projectInfo.has("selected_tables")
                && !projectInfo.get("selected_tables").isJsonNull()
                && projectInfo.get("selected_tables").isJsonArray()
                ? projectInfo.get("selected_tables").getAsJsonArray() : null;
        String serverType = projectInfo.has("server_type") && !projectInfo.get("server_type").isJsonNull()
                ? projectInfo.get("server_type").getAsString() : null;
        requireDatabaseServerType(serverType);
        requireExplicitConnectionTableSelection(modelId, selectedTables);
        JsonObject tableFunctionsJson = projectInfo.has("table_functions") && !projectInfo.get("table_functions").isJsonNull()
                ? projectInfo.get("table_functions").getAsJsonObject() : new JsonObject();

        Map<String, FoundryTableConfiguration.TableOptions> tableFunctionsMap = FoundryTableConfiguration.parse(tableFunctionsJson);

        updateProjectStatus(projectId, surfaceId, "generating", "Starting API generation…");

        try (Connection generationConnection = openProjectDatabase(requireProjectConnectionDetails(projectInfo))) {
            generationConnection.setAutoCommit(false);
            String outputDir = System.getProperty("java.io.tmpdir") + "/foundry/" + projectId + "/" + surfaceId;
            String registryDatabaseName;
            List<DbDiscoveredService> endpoints;
            Map<String, JsonObject> requestSchemas = new LinkedHashMap<>();

            if (modelId != null) {
                JsonObject targetDetails = requireProjectConnectionDetails(projectInfo);
                JsonObject model = getModel(modelId, customerId);
                JsonObject modelDefinition = model.getAsJsonObject("model_definition");
                if (schemaName == null || schemaName.isBlank()) {
                    throw new IllegalStateException("Model-backed project is missing a materialization schema.");
                }
                registryDatabaseName = targetDetails.get("database").getAsString();
                updateProgressDetail(projectId, surfaceId, "Materializing detached data model…");
                {
                    Connection conn = generationConnection;
                    try {
                        List<String> materializedTables =
                                FoundryDataModelMaterializer.materialize(conn, schemaName, modelDefinition);
                        List<String> tableNames = selectedMaterializedTables(materializedTables, selectedTables);
                        try (Statement statement = conn.createStatement()) {
                            statement.execute("SET LOCAL search_path = "
                                    + quoteIdentifier(schemaName) + ", public");
                        }
                        requestSchemas.putAll(FoundrySqlFunctionGenerator.generateConfiguredTables(
                                conn,
                                schemaName,
                                tableNames,
                                Path.of(outputDir, "generated_functions"),
                                tableFunctionsMap));
                        endpoints = FoundryDbScanner.scanGeneratedFunctions(
                                conn,
                                registryDatabaseName,
                                List.of(schemaName),
                                true,
                                requestSchemas);
                    } catch (Exception failure) {
                        conn.rollback();
                        throw failure;
                    }
                }
            } else {
                if (connectionDetails == null) {
                    throw new IllegalStateException("Connection-backed project is missing connection details.");
                }
                String dbName = connectionDetails.get("database").getAsString();
                registryDatabaseName = dbName;

                List<SelectedTable> tables = List.of();
                if (selectedTables != null && !selectedTables.isEmpty()) {
                    int tableCount = selectedTables.size();
                    updateProgressDetail(projectId, surfaceId, "Connecting to " + dbName + " and generating stored procedures for " + tableCount + " table(s)…");
                    {
                        Connection conn = generationConnection;
                        try {
                            tables = resolveSelectedTables(conn, schemaName, selectedTables);
                            Map<String, List<SelectedTable>> tablesBySchema = new LinkedHashMap<>();
                            for (SelectedTable table : tables) {
                                tablesBySchema.computeIfAbsent(table.schema(), ignored -> new ArrayList<>()).add(table);
                            }
                            for (Map.Entry<String, List<SelectedTable>> entry : tablesBySchema.entrySet()) {
                                String tableSchema = entry.getKey();
                                List<String> tableNames = entry.getValue().stream().map(SelectedTable::table).toList();
                                Map<String, FoundryTableConfiguration.TableOptions> schemaFunctions = new LinkedHashMap<>(tableFunctionsMap);
                                for (SelectedTable table : entry.getValue()) {
                                    FoundryTableConfiguration.TableOptions functions = tableFunctionsMap.get(table.qualifiedName());
                                    if (functions == null) {
                                        functions = tableFunctionsMap.get(table.table());
                                    }
                                    if (functions != null) {
                                        schemaFunctions.put(table.table(), functions);
                                    }
                                }
                                try (var stmt = conn.createStatement()) {
                                    stmt.execute("SET LOCAL search_path = " + quoteIdentifier(tableSchema) + ", public");
                                }
                                requestSchemas.putAll(FoundrySqlFunctionGenerator.generateConfiguredTables(
                                        conn,
                                        tableSchema,
                                        tableNames,
                                        Path.of(outputDir, "generated_functions", tableSchema),
                                        schemaFunctions));
                            }
                        } catch (Exception failure) {
                            conn.rollback();
                            throw failure;
                        }
                    }
                    updateProgressDetail(projectId, surfaceId, "Stored procedures created. Scanning schemas for endpoints…");
                }

                Set<String> selectedSchemas = tables.stream()
                        .map(SelectedTable::schema)
                        .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
                if (selectedSchemas.isEmpty() && schemaName != null && !schemaName.isBlank()) {
                    selectedSchemas.add(schemaName);
                }
                updateProgressDetail(projectId, surfaceId, "Scanning selected schemas for JSON→JSON endpoints…");
                {
                    Connection conn = generationConnection;
                    endpoints = tables.isEmpty()
                            ? FoundryDbScanner.scanDatabase(conn, dbName, selectedSchemas, false, requestSchemas)
                            : FoundryDbScanner.scanGeneratedFunctions(conn, dbName, selectedSchemas, false, requestSchemas);
                }
            }

            endpoints = endpoints.stream()
                    .map(ep -> new DbDiscoveredService(
                            ep.database(), ep.schema(), ep.function(),
                            ep.database() + "." + ep.schema() + "." + ep.function(),
                            ep.httpMethod(), ep.routePath(),
                                ep.description(), ep.definition(), ep.jsonType(), null))
                    .toList();

            String projectKey = buildProjectKey(projectId, projectName);
            endpoints = com.everyarrow.eventengine.plugins.foundry.domain.FoundryReadableRoutes.apply(
                    projectName, projectInfo.get("surface_name").getAsString(), endpoints, requestSchemas);
            endpoints = namespaceEndpoints(projectKey, endpoints);
            String connectionReference = com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver.reference(
                    projectId, projectInfo.get("customer_server_id").getAsInt());
            for (DbDiscoveredService endpoint : endpoints) {
                endpoint.annotations().databaseConnection = connectionReference;
                endpoint.annotations().secured = new com.everyarrow.eventengine.spi.model.ServiceCallDefinition.SecuredMeta();
                endpoint.annotations().secured.customerId = customerId;
                endpoint.annotations().secured.projectId = projectId;
            }

            updateProgressDetail(projectId, surfaceId, "Building service registry and Postman collection for " + endpoints.size() + " endpoint(s)…");

            FoundryJsonServiceRegistryWriter.write(
                    Path.of(outputDir, "service_registry_db.json"), endpoints, requestSchemas);
            FoundryPostmanCollectionGenerator.writeCollection(
                    endpoints, Path.of(outputDir, "postman.json"), requestSchemas);

            String registryJson = Files.readString(Path.of(outputDir, "service_registry_db.json"));
            String postmanJson = Files.readString(Path.of(outputDir, "postman.json"));
            updateProgressDetail(projectId, surfaceId, "Saving endpoints and generated artifacts…");
            updateProgressDetail(projectId, surfaceId, "Publishing active runtime registry…");
            String publicationDatabase = registryDatabaseName;
            JsonObject activePlugin = new FoundryGenerationRepository().storeAndPublish(
                    projectId, surfaceId, endpoints, registryJson, postmanJson,
                    commit -> publishActiveRegistry(projectId, surfaceId, projectName,
                            publicationDatabase, registryJson, () -> {
                                generationConnection.commit();
                                try { commit.commit(); }
                                catch (Exception failure) {
                                    throw new SQLException("Generated SQL committed but metadata activation failed; regenerate this API surface to reconcile it.", failure);
                                }
                            }));

            updateProjectStatus(projectId, surfaceId, "ready", "API generation complete — " + endpoints.size() + " endpoint(s) available.");

            JsonObject result = new JsonObject();
            result.addProperty("project_id", projectId);
            result.addProperty("endpoints_count", endpoints.size());
            result.addProperty("status", "ready");
            if (activePlugin != null) {
                result.add("active_plugin", activePlugin);
            }
            return result;

        } catch (Exception e) {
            updateProjectStatus(projectId, surfaceId, "error", "Error: " + e.getMessage());
            throw e;
        }
    }

    private JsonObject updateProjectEndpoint(ServiceCall serviceCall) throws Exception {
        requireAuthenticatedPrincipal(serviceCall);
        JsonObject params = serviceCall.getParams();
        String endpointId = requireStringParam(serviceCall, "endpoint_id");
        String projectId = requireStringParam(serviceCall, "project_id");
        String customerId = requireStringParam(serviceCall, "customer_id");
        String method = requireStringParam(serviceCall, "http_method").trim().toUpperCase();
        String routeSuffix = requireStringParam(serviceCall, "route_path").trim();
        String description = params.has("description") && !params.get("description").isJsonNull()
                ? params.get("description").getAsString().trim() : "";

        if (!List.of("GET", "POST", "PUT", "PATCH", "DELETE").contains(method)) {
            throw new SQLException("Unsupported HTTP method: " + method);
        }
        if (!routeSuffix.matches("/[a-z0-9][a-z0-9/_-]*")) {
            throw new SQLException("Route must start with / and contain lowercase letters, numbers, slashes, hyphens, or underscores");
        }
        if (description.length() > 1000) {
            throw new SQLException("Description must be 1000 characters or fewer");
        }

        JsonObject project = getProjectWithServer(projectId, customerId, params.has("surface_id") ? params.get("surface_id").getAsString() : null);
        String projectName = project.get("name").getAsString();
        String projectKey = buildProjectKey(projectId, projectName);
        String routePath = buildPrefixedRoutePath(projectKey, routeSuffix);
        String registryJson;
        String schema;
        String function;

        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement("""
                        SELECT pe.schema_name, pe.db_function, pa.content
                        FROM event_manager.project_endpoint pe
                        JOIN event_manager.project p ON p.id = pe.project_id
                        JOIN LATERAL (
                            SELECT artifact.content
                            FROM event_manager.project_artifact artifact
                            WHERE artifact.project_id = p.id
                              AND artifact.artifact_type = 'service_registry'
                            ORDER BY artifact.version_number DESC
                            LIMIT 1
                        ) pa ON true
                        WHERE pe.id = ?::uuid AND pe.project_id = ?::uuid AND p.customer_id = ?::uuid
                        FOR UPDATE OF pe
                        """)) {
                    ps.setString(1, endpointId);
                    ps.setString(2, projectId);
                    ps.setString(3, customerId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException("Foundry endpoint or registry artifact not found: " + endpointId);
                        }
                        schema = rs.getString(1);
                        function = rs.getString(2);
                        registryJson = rs.getString(3);
                    }
                }

                JsonArray registry = JsonParser.parseString(registryJson).getAsJsonArray();
                boolean updated = false;
                for (JsonElement element : registry) {
                    JsonObject entry = element.getAsJsonObject();
                    if (schema.equals(getRequiredString(entry, "schema"))
                            && function.equals(getRequiredString(entry, "function"))) {
                        entry.addProperty("httpMethod", method);
                        entry.addProperty("routePath", routePath);
                        entry.addProperty("description", description);
                        updated = true;
                        break;
                    }
                }
                if (!updated) {
                    throw new SQLException("Endpoint registry entry not found for " + schema + "." + function);
                }
                registryJson = new GsonBuilder().setPrettyPrinting().create().toJson(registry);

                try (PreparedStatement ps = conn.prepareStatement("""
                        SELECT 1
                        FROM event_manager.project_endpoint
                        WHERE project_id = ?::uuid AND id <> ?::uuid
                          AND http_method = ? AND route_path = ?
                        LIMIT 1
                        """)) {
                    ps.setString(1, projectId);
                    ps.setString(2, endpointId);
                    ps.setString(3, method);
                    ps.setString(4, routePath);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            throw new SQLException("Another endpoint already uses " + method + " " + routePath);
                        }
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE event_manager.project_endpoint
                        SET http_method = ?, route_path = ?, description = ?
                        WHERE id = ?::uuid AND project_id = ?::uuid
                        """)) {
                    ps.setString(1, method);
                    ps.setString(2, routePath);
                    ps.setString(3, description);
                    ps.setString(4, endpointId);
                    ps.setString(5, projectId);
                    ps.executeUpdate();
                }
                artifactRepository.store(
                        conn, projectId, "service_registry", registryJson, "ENDPOINT_UPDATE");
                conn.commit();
            } catch (Exception error) {
                conn.rollback();
                throw error;
            }
        }

        JsonArray registry = JsonParser.parseString(registryJson).getAsJsonArray();
        Map<String, JsonObject> requestSchemas = FoundryRequestSchemas.extract(registry);
        List<DbDiscoveredService> endpoints = new java.util.ArrayList<>();
        for (JsonElement element : registry) {
            JsonObject entry = element.getAsJsonObject();
            endpoints.add(new DbDiscoveredService(
                    getRequiredString(entry, "database"), getRequiredString(entry, "schema"),
                    getRequiredString(entry, "function"), getRequiredString(entry, "serviceType"),
                    getRequiredString(entry, "httpMethod"), getRequiredString(entry, "routePath"),
                    entry.has("description") ? entry.get("description").getAsString() : "",
                    null, entry.has("jsonType") ? entry.get("jsonType").getAsString() : null, null));
        }
        Path postmanPath = Files.createTempFile("foundry-postman-", ".json");
        try {
            FoundryPostmanCollectionGenerator.writeCollection(endpoints, postmanPath, requestSchemas);
            storeArtifact(projectId, "postman_collection", Files.readString(postmanPath));
        } finally {
            Files.deleteIfExists(postmanPath);
        }

        JsonObject details = project.has("connection_details") && project.get("connection_details").isJsonObject()
                ? project.getAsJsonObject("connection_details") : null;
        String databaseName = details != null && details.has("database")
                ? details.get("database").getAsString()
                : System.getenv().getOrDefault("DB_NAME", "EveryArrow");
        publishActiveRegistry(projectId, project.get("surface_id").getAsString(), projectName, databaseName, registryJson);

        JsonObject result = new JsonObject();
        result.addProperty("id", endpointId);
        result.addProperty("http_method", method);
        result.addProperty("route_path", routePath);
        result.addProperty("description", description);
        return result;
    }

    private JsonObject getProjectWithServer(String projectId, String customerId, String surfaceId) throws SQLException {
        if (surfaceId == null || surfaceId.isBlank()) throw new IllegalArgumentException("surface_id is required");
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT jsonb_build_object(
                         'id', p.id,
                         'name', p.name,
                         'model_id', fp.model_id,
                         'schema_name', fp.schema_name,
                         'selected_tables', fp.selected_tables,
                         'table_functions', fp.table_functions,
                         'surface_id', fp.surface_id,
                         'surface_name', fp.name,
                         'description', fp.description,
                         'connection_details', cs.connection_properties,
                         'customer_server_id', fp.customer_server_id,
                         'server_type', ss.type
                     )
                     FROM event_manager.project p
                     JOIN event_manager.foundry_project_profile fp ON fp.project_id = p.id
                     JOIN connector.customer_server cs ON fp.customer_server_id = cs.id
                         AND cs.customer_id = p.customer_id
                     JOIN connector.supported_servers ss ON cs.supported_server_id = ss.id
                     WHERE p.id = ?::uuid AND p.customer_id = ?::uuid
                       AND p.status = 'ACTIVE' AND fp.surface_id = ?::uuid
                     """)) {
            ps.setString(1, projectId);
            ps.setString(2, customerId);
            ps.setString(3, surfaceId);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                JsonObject project = JsonUtils.getGson().fromJson(rs.getString(1), JsonObject.class);
                if (project.has("connection_details") && project.get("connection_details").isJsonObject()) {
                    ServerHelper.decryptConnectionDetails(project.getAsJsonObject("connection_details"));
                }
                return project;
            }
            throw new SQLException("Project not found: " + projectId);
        }
    }

    private JsonObject requireProjectConnectionDetails(JsonObject project) throws SQLException {
        if (!project.has("connection_details") || !project.get("connection_details").isJsonObject()) {
            throw new SQLException("Foundry project requires a selected target database connection");
        }
        return project.getAsJsonObject("connection_details");
    }

    private Connection openProjectDatabase(JsonObject details) throws SQLException {
        String username = details.has("username") && !details.get("username").isJsonNull()
                ? details.get("username").getAsString()
                : details.get("user").getAsString();
        return FoundryDatabaseConnections.openPostgres(
                details.get("host").getAsString(),
                details.get("port").getAsInt(),
                details.get("database").getAsString(),
                username,
                details.get("password").getAsString());
    }

    private JsonObject getModel(String modelId, String customerId) throws SQLException {
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT jsonb_build_object(
                         'id', m.id,
                         'name', m.name,
                         'dialect', m.dialect,
                         'model_definition', mv.model_definition
                     )
                     FROM event_manager.model m
                     JOIN LATERAL (
                         SELECT model_definition
                         FROM event_manager.model_version
                         WHERE model_id = m.id
                           AND COALESCE(is_active_row, true)
                         ORDER BY version_number DESC
                         LIMIT 1
                     ) mv ON true
                     WHERE m.id = ?::uuid
                       AND m.customer_id = ?::uuid
                       AND COALESCE(m.is_active_row, true)
                     """)) {
            ps.setString(1, modelId);
            ps.setString(2, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JsonUtils.getGson().fromJson(rs.getString(1), JsonObject.class);
                }
            }
        }
        throw new SQLException("Model not found: " + modelId);
    }

    private void updateProjectStatus(String projectId, String surfaceId, String status, String detail) throws SQLException {
        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            new FoundrySurfaceStatusRepository()
                    .setStatus(conn, projectId, surfaceId, status, detail);
        }
    }

    private void updateProgressDetail(String projectId, String surfaceId, String detail) {
        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            new FoundrySurfaceStatusRepository()
                    .setProgress(conn, projectId, surfaceId, detail);
        } catch (SQLException e) {
            logger.warn("Failed to update progress detail for surface {} in project {}: {}", surfaceId, projectId, e.getMessage());
        }
    }
    private void storeArtifact(String projectId, String artifactType, String content) throws SQLException {
        artifactRepository.store(projectId, artifactType, content, "API_GENERATION");
    }

    private JsonObject publishActiveRegistry(String projectId, String surfaceId,
                                             String projectName,
                                             String databaseName,
                                             String registryJson) throws Exception {
        return publishActiveRegistry(projectId, surfaceId, projectName, databaseName, registryJson, () -> { });
    }

    private JsonObject publishActiveRegistry(String projectId, String surfaceId, String projectName,
                                             String databaseName, String registryJson,
                                             com.everyarrow.eventengine.plugins.foundry.domain.FoundryActiveRegistryPublisher.ActivationCommit commit) throws Exception {
        if (engine == null || engine.getPluginManager() == null) {
            commit.commit();
            return null;
        }

        Path pluginDir = resolveActivePluginDirectory(projectId);
        Files.createDirectories(pluginDir);

        String projectKey = buildProjectKey(projectId, projectName);
        String fileName = "service_registry_" + UUID.fromString(surfaceId) + ".json";
        Path registryPath = FoundryActiveRegistryPolicy.resolveRegistryPath(pluginDir, fileName);
        String activeRegistryJson = buildActiveRegistryJson(projectKey, registryJson);

        // Plugin discovery loads registry files before background plugins start. Avoid
        // registering an identical file a second time during an in-place restart.
        if (Files.isRegularFile(registryPath)
                && activeRegistryJson.equals(Files.readString(registryPath, StandardCharsets.UTF_8))) {
            commit.commit();
            return activePluginDetails(pluginDir, registryPath, projectKey);
        }

        List<Path> managedFiles;
        try (Stream<Path> files = Files.list(pluginDir)) {
            // Each surface owns one file; publishing it must preserve sibling surfaces in the project plugin.
            managedFiles = files.filter(path -> path.equals(registryPath)).toList();
        }
        com.everyarrow.eventengine.plugins.foundry.domain.FoundryActiveRegistryPublisher.publish(
                registryPath, activeRegistryJson, managedFiles, this::reloadRuntimeRegistry, commit);

        return activePluginDetails(pluginDir, registryPath, projectKey);
    }

    private JsonObject activePluginDetails(Path pluginDir, Path registryPath, String projectKey) {
        JsonObject activePlugin = new JsonObject();
        activePlugin.addProperty("plugin_id", pluginDir.getFileName().toString());
        activePlugin.addProperty("registry_file", registryPath.toString());
        activePlugin.addProperty("service_prefix", "foundry." + projectKey);
        return activePlugin;
    }

    private void removeActivePlugin(String projectId) throws Exception {
        if (engine == null || engine.getPluginManager() == null) return;
        Path pluginDir = resolveActivePluginDirectory(projectId);
        clearManagedRegistryFiles(pluginDir);
    }

    private void clearManagedRegistryFiles(Path pluginDir) throws Exception {
        if (!Files.isDirectory(pluginDir)) {
            return;
        }

        try (Stream<Path> paths = Files.list(pluginDir)) {
            for (Path path : paths.filter(this::isServiceRegistryFile).toList()) {
                Files.writeString(path, "[]", StandardCharsets.UTF_8);
                reloadRuntimeRegistry(path);
                Files.deleteIfExists(path);
            }
        }
    }

    private void reloadRuntimeRegistry(Path registryPath) throws Exception {
        if (engine == null) {
            return;
        }

        try {
            Object syncService = engine.getClass().getMethod("getJsonServiceRegistrySyncService").invoke(engine);
            if (syncService != null) {
                syncService.getClass().getMethod("reloadFile", Path.class).invoke(syncService, registryPath);
                return;
            }
        } catch (NoSuchMethodException ignored) {
            // Older engine builds do not expose the JSON registry sync service.
        }

        engine.getPluginManager().loadPlugins();
    }

    private String buildActiveRegistryJson(String projectKey, String registryJson) {
        JsonArray entries = JsonParser.parseString(registryJson).getAsJsonArray();
        JsonArray rewritten = new JsonArray();

        for (JsonElement element : entries) {
            JsonObject entry = element.getAsJsonObject().deepCopy();
            entry.remove("definition");
            String database = sanitizeServiceSegment(getRequiredString(entry, "database"));
            String schema = sanitizeServiceSegment(getRequiredString(entry, "schema"));
            String function = sanitizeServiceSegment(getRequiredString(entry, "function"));

            entry.addProperty("serviceType", "foundry." + projectKey + "." + database + "." + schema + "." + function);
            // The persisted generator route is authoritative for publication and restart.
            getRequiredString(entry, "routePath");

            JsonObject annotations = entry.has("annotations") && entry.get("annotations").isJsonObject()
                    ? entry.getAsJsonObject("annotations")
                    : new JsonObject();
            JsonObject monitored = annotations.has("monitored") && annotations.get("monitored").isJsonObject()
                    ? annotations.getAsJsonObject("monitored")
                    : new JsonObject();

            monitored.addProperty("application", "foundry");
            monitored.addProperty("system", projectKey);
            if (!monitored.has("description") && entry.has("description") && !entry.get("description").isJsonNull()) {
                monitored.addProperty("description", entry.get("description").getAsString());
            }

            annotations.add("monitored", monitored);
            JsonObject call = annotations.has("call") && annotations.get("call").isJsonObject()
                    ? annotations.getAsJsonObject("call")
                    : new JsonObject();
            call.addProperty("applicationKey", "foundry-plugin");
            call.addProperty("open", false);
            annotations.add("call", call);
            entry.add("annotations", annotations);
            rewritten.add(entry);
        }

        return new GsonBuilder().setPrettyPrinting().create().toJson(rewritten);
    }

    private Path resolveActivePluginDirectory(String projectId) {
        Path pluginsRoot = engine.getPluginManager().getPluginDirectory().toPath().toAbsolutePath().normalize();
        return FoundryActiveRegistryPolicy.resolvePluginDirectory(pluginsRoot, projectId);
    }

    private String buildRegistryFileName(String databaseName, String projectName, String projectId) {
        return "service_registry_"
                + sanitizeFileSegment(databaseName)
                + "_"
                + sanitizeFileSegment(projectName)
                + "_"
                + sanitizeFileSegment(projectId.substring(0, Math.min(projectId.length(), 8)))
                + ".json";
    }

    private String buildProjectKey(String projectId, String projectName) {
        return sanitizeServiceSegment(projectName) + "_" + sanitizeServiceSegment(projectId.substring(0, Math.min(projectId.length(), 8)));
    }

    private List<DbDiscoveredService> namespaceEndpoints(String projectKey,
                                                          List<DbDiscoveredService> endpoints) {
        return endpoints.stream()
                .map(endpoint -> new DbDiscoveredService(
                        endpoint.database(),
                        endpoint.schema(),
                        endpoint.function(),
                        "foundry." + projectKey + "."
                                + sanitizeServiceSegment(endpoint.database()) + "."
                                + sanitizeServiceSegment(endpoint.schema()) + "."
                                + sanitizeServiceSegment(endpoint.function()),
                        endpoint.httpMethod(),
                        endpoint.routePath(),
                        endpoint.description(),
                        endpoint.definition(),
                        endpoint.jsonType(),
                        endpoint.annotations() == null
                                ? new com.everyarrow.eventengine.spi.model.ServiceCallDefinition.Annotations()
                                : endpoint.annotations()))
                .toList();
    }

    private String buildPrefixedRoutePath(String projectKey, String originalRoutePath) {
        String normalized = originalRoutePath == null ? "" : originalRoutePath.trim();
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        String routePrefix = buildRoutePrefix(projectKey);
        return normalized.equals(routePrefix) || normalized.startsWith(routePrefix + "/")
                ? normalized
                : routePrefix + normalized;
    }

    private String buildRoutePrefix(String projectKey) {
        return ACTIVE_ROUTE_PREFIX + "/" + sanitizePathSegment(projectKey);
    }

    private String getRequiredString(JsonObject entry, String property) {
        if (!entry.has(property) || entry.get(property).isJsonNull()) {
            throw new IllegalStateException("Generated registry entry is missing required property: " + property);
        }
        return entry.get(property).getAsString();
    }

    private boolean isServiceRegistryFile(Path path) {
        String fileName = path.getFileName().toString();
        return fileName.startsWith("service_registry") && fileName.endsWith(".json");
    }

    private String sanitizeServiceSegment(String value) {
        String normalized = value == null ? "generated" : value.trim().toLowerCase().replaceAll("[^a-z0-9]+", "_");
        normalized = normalized.replaceAll("_+", "_").replaceAll("^_+|_+$", "");
        return normalized.isBlank() ? "generated" : normalized;
    }

    private String sanitizeFileSegment(String value) {
        String normalized = value == null ? "generated" : value.trim().toLowerCase().replaceAll("[^a-z0-9._-]+", "-");
        normalized = normalized.replaceAll("-+", "-").replaceAll("^-+|-+$", "");
        return normalized.isBlank() ? "generated" : normalized;
    }

    private String sanitizePathSegment(String value) {
        String normalized = value == null ? "generated" : value.trim().toLowerCase().replaceAll("[^a-z0-9-]+", "-");
        normalized = normalized.replaceAll("-+", "-").replaceAll("^-+|-+$", "");
        return normalized.isBlank() ? "generated" : normalized;
    }

    private void requireAuthenticatedPrincipal(ServiceCall serviceCall) {
        SecurityContext context = serviceCall == null ? null : serviceCall.getSecurityContext();
        if (context == null || !context.isAuthenticated()) {
            throw new SecurityAccessDeniedException(
                    "Foundry generated registry activation requires an authenticated principal");
        }
    }

    private String testConnection(ServiceCall serviceCall) {
        JsonObject serverJson = serviceCall.getParams().get("server").getAsJsonObject();
        FoundryConnectionPolicy.validateServerJson(serverJson);
        ClassLoader originalCL = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
            try (IOServer server = PipelineMetadataUtils.deserializeServer(serverJson, null, true)) {
                server.init();
                server.testConnection();
            }
            validatePostgresGenerationAccess(serverJson);
        } catch (Exception e) {
            throw new RuntimeException("Connection test failed: " + e.getMessage(), e);
        } finally {
            Thread.currentThread().setContextClassLoader(originalCL);
        }
        JsonObject result = new JsonObject();
        result.addProperty("connected", true);
        return result.toString();
    }

    private void preserveExistingProtectedConnectionFields(ServiceCall serviceCall) throws SQLException {
        JsonObject params = serviceCall.getParams();
        String customerId = requireStringParam(serviceCall, "customer_id");
        int serverId = params.get("id").getAsInt();
        JsonObject existingConnectionProperties = loadExistingCustomerServerConnectionProperties(serverId, customerId);
        ServerHelper.preserveExistingProtectedConnectionFields(params, existingConnectionProperties);
    }

    private JsonObject loadExistingCustomerServerConnectionProperties(int serverId, String customerId) throws SQLException {
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT connection_properties
                     FROM connector.customer_server
                     WHERE id = ? AND customer_id = ?::uuid
                     """)) {
            ps.setInt(1, serverId);
            ps.setString(2, customerId);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return JsonUtils.getGson().fromJson(rs.getString(1), JsonObject.class);
            }
            throw new SQLException("Customer server not found: " + serverId);
        }
    }

    private void validatePostgresGenerationAccess(JsonObject serverJson) throws Exception {
        if (!isPostgresServer(serverJson) || !serverJson.has("connectionDetails") || !serverJson.get("connectionDetails").isJsonObject()) {
            return;
        }

        JsonObject connectionDetails = serverJson.getAsJsonObject("connectionDetails");
        String host = getOptionalString(connectionDetails, "host");
        Integer port = getOptionalInt(connectionDetails, "port");
        String database = getOptionalString(connectionDetails, "database");
        String username = getOptionalString(connectionDetails, "username");
        if (username == null || username.isBlank()) {
            username = getOptionalString(connectionDetails, "user");
        }
        String password = getOptionalString(connectionDetails, "password");
        String schema = getOptionalString(connectionDetails, "schema");
        if (schema == null || schema.isBlank()) {
            schema = "public";
        }

        if (host == null || port == null || database == null || username == null || password == null) {
            return;
        }

        String probeFunction = "__foundry_generation_probe_" + System.currentTimeMillis();
        String qualifiedFunction = quoteIdentifier(schema) + "." + quoteIdentifier(probeFunction);
        boolean created = false;

        try (Connection conn = FoundryDatabaseConnections.openPostgres(host, port, database, username, password);
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE SCHEMA IF NOT EXISTS " + quoteIdentifier(schema));
            stmt.execute("CREATE OR REPLACE FUNCTION " + qualifiedFunction + "(params JSON) RETURNS JSON LANGUAGE plpgsql AS $$ BEGIN RETURN params; END; $$;");
            created = true;
        } catch (SQLException e) {
            throw new RuntimeException(buildGenerationAccessMessage(schema, e), e);
        } finally {
            if (created) {
                try (Connection conn = FoundryDatabaseConnections.openPostgres(host, port, database, username, password);
                     Statement stmt = conn.createStatement()) {
                    stmt.execute("DROP FUNCTION IF EXISTS " + qualifiedFunction + "(JSON);");
                } catch (SQLException e) {
                    logger.warn("Failed to clean up Foundry generation probe function {}: {}", qualifiedFunction, e.getMessage());
                }
            }
        }
    }

    private boolean isPostgresServer(JsonObject serverJson) {
        if (!serverJson.has("connectionDetails") || !serverJson.get("connectionDetails").isJsonObject()) {
            return false;
        }

        JsonObject connectionDetails = serverJson.getAsJsonObject("connectionDetails");
        for (var entry : connectionDetails.entrySet()) {
            if (!entry.getValue().isJsonPrimitive()) {
                continue;
            }

            String key = entry.getKey().toLowerCase();
            String value = entry.getValue().getAsString().toLowerCase();
            if (key.endsWith("type") && value.contains("postgres")) {
                return true;
            }
        }

        return false;
    }

    private String buildGenerationAccessMessage(String schema, SQLException exception) {
        String message = exception.getMessage();
        if (message != null && message.contains("permission denied for schema ea_database")) {
            return "Connection succeeded, but Foundry generation cannot create functions in schema '" + schema
                    + "' because the target database's DDL trigger requires access to schema 'ea_database'. Use a database user with the required DDL privileges or grant USAGE on schema ea_database.";
        }
        return "Connection succeeded, but Foundry generation requires CREATE FUNCTION privileges in schema '"
                + schema + "'. Probe failed: " + message;
    }

    private String getOptionalString(JsonObject object, String property) {
        if (!object.has(property) || object.get(property).isJsonNull()) {
            return null;
        }
        return object.get(property).getAsString();
    }

    private Integer getOptionalInt(JsonObject object, String property) {
        if (!object.has(property) || object.get(property).isJsonNull()) {
            return null;
        }
        return object.get(property).getAsInt();
    }

    private String quoteIdentifier(String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }

    private List<String> selectedMaterializedTables(List<String> materializedTables, JsonArray selectedTables) {
        if (selectedTables == null || selectedTables.isEmpty()) {
            return materializedTables;
        }

        java.util.LinkedHashSet<String> requested = new java.util.LinkedHashSet<>();
        for (JsonElement selected : selectedTables) {
            String tableName = selected.getAsString().trim();
            int separator = tableName.lastIndexOf('.');
            requested.add(separator >= 0 ? tableName.substring(separator + 1) : tableName);
        }

        List<String> selectedMaterialized = materializedTables.stream()
                .filter(requested::contains)
                .toList();
        java.util.LinkedHashSet<String> missing = new java.util.LinkedHashSet<>(requested);
        missing.removeAll(selectedMaterialized);
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException(
                    "The selected Order tables were not present in the validated model: " + String.join(", ", missing));
        }
        return selectedMaterialized;
    }

    static void requireExplicitConnectionTableSelection(String modelId, JsonArray selectedTables) {
        if (modelId == null && (selectedTables == null || selectedTables.isEmpty())) {
            throw new IllegalArgumentException(
                    "Connection-backed Foundry projects require at least one explicitly selected table.");
        }
    }

    static void requireDatabaseServerType(String serverType) {
        if (!"Database".equals(serverType)) {
            throw new IllegalArgumentException(
                    "Foundry projects require a database connection.");
        }
    }

    static List<SelectedTable> resolveSelectedTables(Connection connection, String defaultSchema,
                                                     JsonArray selectedTables) throws SQLException {
        return com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableSelection.resolve(connection, defaultSchema, selectedTables);
    }
    private String createApiKey(ServiceCall serviceCall) throws Exception {
        JsonObject params = FoundryApiKeyPolicy.buildCreateParams(
                serviceCall.getParams(),
                Environment.getInstance().get("FOUNDRY_CONSOLE_ID"));
        ServiceCall sc = newServiceCall(serviceCall, params, "security.access_control.api_key_create");
        return engine.execute(sc).getBody().toString();
    }

    private String deleteApiKey(ServiceCall serviceCall) throws Exception {
        ServiceCall sc = newServiceCall(
                serviceCall,
                serviceCall.getParams(),
                "security.access_control.api_key_delete");
        return engine.execute(sc).getBody().toString();
    }

}
