package com.everyarrow.eventengine.plugins.foundry.processors;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.utility.metadata.PipelineMetadataUtils;
import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionPolicy;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryArtifactRepository;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryDatabaseConnections;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryPostgresHelper;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryPostmanCollectionGenerator;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryRequestScope;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryRequestSchemas;
import com.everyarrow.eventengine.plugins.foundry.domain.ServerHelper;
import com.everyarrow.eventengine.plugins.foundry.model.FoundryQueryType;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryEndpointInspectionRepository;
import com.everyarrow.utilities.json.JsonUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.everyarrow.dittoe.schema.Field;
import org.everyarrow.dittoe.schema.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class FoundryQueryHandler extends BaseProcessor {
    private static final Logger logger = LoggerFactory.getLogger(FoundryQueryHandler.class);
    private final FoundryPostgresHelper postgresHelper = new FoundryPostgresHelper();
    private final FoundryArtifactRepository artifactRepository = new FoundryArtifactRepository();

    public FoundryQueryHandler(Engine engine) {
        super(engine);
    }

    public JsonObject execute(ServiceCall parentCall) throws Exception {
        return executeDispatch(safeParentCall(parentCall, "foundry_query_dispatch"));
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

        // Unwrap legacy /query dispatch format: { "type": "...", "params": { ... } }
        if (params.has("type") && params.has("params") && params.get("params").isJsonObject()) {
            type = params.get("type").getAsString();
            params = params.get("params").getAsJsonObject();
        }
        type = requireAllowedQueryType(type);
        params = requestScope.applyTo(params);
        params = applyResolvedSecurityScope(params);

        ServiceCall serviceCall = newServiceCall(parentCall, params, type);

        try {
            Object data = trackProcessor(serviceCall, trackedCall -> switch (FoundryQueryType.valueOf(trackedCall.getType())) {
                case get_foundry_projects -> getProjects(trackedCall);
                case get_foundry_project -> getProject(trackedCall);
                case get_foundry_project_endpoints -> getProjectEndpoints(trackedCall);
                case get_foundry_project_endpoint -> getProjectEndpoint(trackedCall);
                case get_foundry_project_artifacts -> getProjectArtifacts(trackedCall);
                case get_foundry_project_artifact -> getProjectArtifactVersion(trackedCall);
                case get_foundry_postman_collection -> getProjectArtifact(trackedCall, "postman_collection");
                case get_foundry_service_registry -> getProjectArtifact(trackedCall, "service_registry");
                case regenerate_foundry_postman -> regeneratePostmanFromRegistry(trackedCall);
                case get_supported_servers_with_properties -> getSupportedServersWithProperties(trackedCall);
                case get_server_strategies -> getServerStrategies(trackedCall);
                case get_customer_servers -> redactCustomerServers(getCustomerServers(trackedCall));
                case get_server_resources -> getServerResources(trackedCall);
                case get_resource_fields -> getResourceFields(trackedCall);
                case api_key_list_by_principal -> getApiKeys(trackedCall);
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

        } catch (Exception e) {
            logger.error("Error handling query: {}", serviceCall.getType(), e);
            throw e;
        }
    }

    private String requireAllowedQueryType(String type) {
        if (type == null || type.isBlank() || type.contains(".")) {
            throw disallowedQueryType(type);
        }
        if (Arrays.stream(FoundryQueryType.values()).noneMatch(t -> t.name().equals(type))) {
            throw disallowedQueryType(type);
        }
        return type;
    }

    private SecurityAccessDeniedException disallowedQueryType(String type) {
        return new SecurityAccessDeniedException("Foundry query dispatch type is not allowed: " + safeDispatchType(type));
    }

    private String safeDispatchType(String type) {
        return type == null || type.isBlank() ? "unknown" : type.trim();
    }

    private String getProjects(ServiceCall serviceCall) throws SQLException {
        String customerId = requireStringParam(serviceCall, "customer_id");
        String projectId = optionalStringParam(serviceCall, "project_id");
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            return new com.everyarrow.eventengine.plugins.foundry.domain.FoundryProjectOverviewRepository()
                    .list(connection, customerId, projectId);
        }
    }
    private String getProject(ServiceCall serviceCall) throws SQLException {
        String projectId = requireStringParam(serviceCall, "id");
        String surfaceId = requireStringParam(serviceCall, "surface_id");
        String customerId = requireStringParam(serviceCall, "customer_id");

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT jsonb_build_object(
                         'id', p.id,
                         'name', p.name,
                         'surface_id', fp.surface_id,
                         'surface_name', fp.name, 'description', fp.description,
                         'model_id', fp.model_id,
                         'model_name', m.name,
                         'source_kind', CASE
                             WHEN fp.project_id IS NULL THEN NULL
                             WHEN fp.model_id IS NULL THEN 'connection'
                             ELSE 'model'
                         END,
                         'status', COALESCE(fp.generation_status, 'not_configured'),
                         'status_detail', fp.generation_status_detail,
                         'schema_name', fp.schema_name,
                         'selected_tables', COALESCE(fp.selected_tables, '[]'::jsonb),
                         'customer_server_id', fp.customer_server_id,
                         'server_name', cs.name,
                         'server_type', ss.type,
                         'endpoint_count', (SELECT count(*) FROM event_manager.project_endpoint pe WHERE pe.project_id = p.id AND pe.surface_id = fp.surface_id),
                         'created_at', p.created_at,
                         'updated_at', GREATEST(p.updated_at, fp.updated_at)
                     )
                     FROM event_manager.project p
                     LEFT JOIN event_manager.foundry_project_profile fp ON fp.project_id = p.id
                     LEFT JOIN connector.customer_server cs ON fp.customer_server_id = cs.id
                     LEFT JOIN connector.supported_servers ss ON cs.supported_server_id = ss.id
                     LEFT JOIN event_manager.model m ON fp.model_id = m.id
                     WHERE p.id = ?::uuid
                       AND p.customer_id = ?::uuid
                       AND p.status = 'ACTIVE' AND fp.surface_id = ?::uuid
                     """)) {
            ps.setString(1, projectId);
            ps.setString(2, customerId);
            ps.setString(3, surfaceId);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return rs.getString(1);
            }
            throw new SQLException("Project not found: " + projectId);
        }
    }

    private String getProjectEndpoints(ServiceCall serviceCall) throws SQLException {
        String projectId = requireStringParam(serviceCall, "project_id");
        String surfaceId = requireStringParam(serviceCall, "surface_id");
        String customerId = requireStringParam(serviceCall, "customer_id");
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            return new FoundryEndpointInspectionRepository().list(connection, projectId, surfaceId, customerId);
        }
    }
    private JsonObject getProjectEndpoint(ServiceCall serviceCall) throws SQLException {
        String endpointId = requireStringParam(serviceCall, "endpoint_id");
        String projectId = requireStringParam(serviceCall, "project_id");
        String customerId = requireStringParam(serviceCall, "customer_id");

        JsonObject endpoint;
        JsonObject connectionDetails = null;
        String registryJson = null;
        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            var inspection = new FoundryEndpointInspectionRepository().load(conn, endpointId, projectId, customerId);
            endpoint = JsonUtils.getGson().fromJson(inspection.endpointJson(), JsonObject.class);
            if (inspection.connectionJson() != null) {
                connectionDetails = JsonUtils.getGson().fromJson(inspection.connectionJson(), JsonObject.class);
                ServerHelper.decryptConnectionDetails(connectionDetails);
            }
            registryJson = inspection.registryJson();
        }
        try (Connection target = openProjectDatabase(connectionDetails)) {
            endpoint.add("function", loadFunctionDefinition(
                    target,
                    endpoint.get("schema_name").getAsString(),
                    endpoint.get("db_function").getAsString()));
        }
        if (registryJson != null && !registryJson.isBlank()) {
            JsonObject requestSchema = FoundryRequestSchemas.findByServiceType(
                    com.google.gson.JsonParser.parseString(registryJson).getAsJsonArray(),
                    endpoint.get("service_type").getAsString());
            if (requestSchema != null) {
                endpoint.add("request_schema", requestSchema);
            }
        }
        endpoint.addProperty("authentication_required", true);
        return endpoint;
    }

    private Connection openProjectDatabase(JsonObject details) throws SQLException {
        if (details == null) {
            throw new SQLException("Foundry project is missing target database connection details");
        }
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

    private JsonObject loadFunctionDefinition(Connection conn, String schema, String function) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT p.oid::text,
                       pg_get_function_identity_arguments(p.oid),
                       pg_get_function_result(p.oid),
                       pg_get_functiondef(p.oid)
                FROM pg_proc p
                JOIN pg_namespace n ON n.oid = p.pronamespace
                WHERE n.nspname = ? AND p.proname = ?
                ORDER BY (pg_get_function_identity_arguments(p.oid) IN ('json', 'jsonb')) DESC,
                         p.oid
                LIMIT 1
                """)) {
            ps.setString(1, schema);
            ps.setString(2, function);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Database function no longer exists: " + schema + "." + function);
                }
                JsonObject result = new JsonObject();
                result.addProperty("oid", rs.getString(1));
                result.addProperty("arguments", rs.getString(2));
                result.addProperty("result", rs.getString(3));
                result.addProperty("definition", rs.getString(4));
                return result;
            }
        }
    }

    private JsonObject regeneratePostmanFromRegistry(ServiceCall serviceCall) throws Exception {
        String projectId = requireStringParam(serviceCall, "project_id");
        String customerId = requireStringParam(serviceCall, "customer_id");
        String surfaceId = requireStringParam(serviceCall, "surface_id");

        String registryJson;
        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            registryJson = artifactRepository.latestContent(conn,projectId,surfaceId,customerId,"service_registry");
        }
        if (registryJson == null) throw new SQLException("No service registry found for surface. Run full API generation first.");
        JsonArray arr = com.google.gson.JsonParser.parseString(registryJson).getAsJsonArray();
        java.util.Map<String, JsonObject> requestSchemas = FoundryRequestSchemas.extract(arr);
        java.util.List<DbDiscoveredService> endpoints = new java.util.ArrayList<>();
        for (com.google.gson.JsonElement el : arr) {
            com.google.gson.JsonObject o = el.getAsJsonObject();
            endpoints.add(new DbDiscoveredService(
                    o.has("database")    ? o.get("database").getAsString()    : null,
                    o.has("schema")      ? o.get("schema").getAsString()      : null,
                    o.has("function")    ? o.get("function").getAsString()    : null,
                    o.has("serviceType") ? o.get("serviceType").getAsString() : null,
                    o.has("httpMethod")  ? o.get("httpMethod").getAsString()  : "POST",
                    o.has("routePath")   ? o.get("routePath").getAsString()   : null,
                    o.has("description") ? o.get("description").getAsString() : null,
                    o.has("definition")  ? o.get("definition").getAsString()  : null,
                    o.has("jsonType")    ? o.get("jsonType").getAsString()    : null,
                    null));
        }

        String outputDir = System.getProperty("java.io.tmpdir") + "/foundry/" + projectId + "/" + surfaceId;
        FoundryPostmanCollectionGenerator.writeCollection(
                endpoints, Path.of(outputDir, "postman.json"), requestSchemas);

        java.io.File postmanFile = new java.io.File(outputDir, "postman.json");
        String postmanJson = java.nio.file.Files.readString(postmanFile.toPath());
        FoundryArtifactRepository.StoredArtifact storedArtifact = artifactRepository.publishPostman(
                projectId, surfaceId, customerId, registryJson, postmanJson);

        JsonObject ok = new JsonObject();
        ok.addProperty("success", true);
        ok.addProperty("message", "Postman collection regenerated from service registry (" + endpoints.size() + " endpoints).");
        ok.add("artifact", storedArtifact.toJson());
        return ok;
    }

    private String getProjectArtifact(ServiceCall serviceCall, String artifactType) throws SQLException {
        String projectId = requireStringParam(serviceCall,"project_id");
        String surfaceId = requireStringParam(serviceCall,"surface_id");
        String customerId = requireStringParam(serviceCall,"customer_id");
        try (Connection conn = ConnectionPool.getPostgresConnection()) {
            String content = artifactRepository.latestContent(conn,projectId,surfaceId,customerId,artifactType);
            return content == null ? "{}" : content;
        }
    }
    private String getProjectArtifacts(ServiceCall serviceCall) throws SQLException {
        String projectId = requireStringParam(serviceCall, "project_id");
        String customerId = requireStringParam(serviceCall, "customer_id");
        String surfaceId = requireStringParam(serviceCall, "surface_id");

        try (Connection connection = ConnectionPool.getPostgresConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT COALESCE(jsonb_agg(artifact_summary ORDER BY
                                 artifact_summary->>'artifact_type',
                                 (artifact_summary->>'version_number')::integer DESC), '[]'::jsonb)
                     FROM (
                         SELECT jsonb_build_object(
                             'id', artifact.id,
                             'project_id', artifact.project_id,
                    'surface_id', artifact.surface_id,
                             'artifact_type', artifact.artifact_type,
                             'version_number', artifact.version_number,
                             'content_sha256', artifact.content_sha256,
                             'lifecycle_state', artifact.lifecycle_state,
                             'producer', artifact.producer,
                             'provenance', artifact.provenance,
                             'metadata', artifact.metadata,
                             'storage_reference', artifact.storage_reference,
                             'embedded_content', artifact.content IS NOT NULL,
                             'content_size_bytes', CASE WHEN artifact.content IS NULL THEN NULL
                                 ELSE octet_length(artifact.content::text) END,
                             'created_at', artifact.created_at,
                             'updated_at', artifact.updated_at
                         ) AS artifact_summary
                         FROM event_manager.project_artifact artifact
                         JOIN event_manager.project project_row ON project_row.id = artifact.project_id
                         WHERE artifact.project_id = ?::uuid
                           AND project_row.customer_id = ?::uuid
                  AND artifact.surface_id = ?::uuid AND project_row.status = 'ACTIVE'
                     ) summaries
                     """)) {
            statement.setString(1, projectId);
            statement.setString(2, customerId);
            statement.setString(3, surfaceId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getString(1) : "[]";
            }
        }
    }

    private JsonObject getProjectArtifactVersion(ServiceCall serviceCall) throws SQLException {
        String projectId = requireStringParam(serviceCall, "project_id");
        String customerId = requireStringParam(serviceCall, "customer_id");
        String surfaceId = requireStringParam(serviceCall, "surface_id");
        JsonObject params = serviceCall.getParams();
        String artifactId = optionalText(params, "artifact_id");
        String artifactType = optionalText(params, "artifact_type");
        Integer version = params.has("version_number") && !params.get("version_number").isJsonNull()
                ? params.get("version_number").getAsInt()
                : null;
        if (artifactId == null && artifactType == null) {
            throw new SQLException("artifact_id or artifact_type is required");
        }

        String selector;
        if (artifactId != null) {
            selector = "AND artifact.id = ?::uuid";
        } else if (version != null) {
            selector = "AND artifact.artifact_type = ? AND artifact.version_number = ?";
        } else {
            selector = "AND artifact.artifact_type = ? ORDER BY artifact.version_number DESC LIMIT 1";
        }

        String sql = """
                SELECT jsonb_build_object(
                    'id', artifact.id,
                    'project_id', artifact.project_id,
                    'surface_id', artifact.surface_id,
                    'artifact_type', artifact.artifact_type,
                    'version_number', artifact.version_number,
                    'content_sha256', artifact.content_sha256,
                    'lifecycle_state', artifact.lifecycle_state,
                    'producer', artifact.producer,
                    'provenance', artifact.provenance,
                    'metadata', artifact.metadata,
                    'storage_reference', artifact.storage_reference,
                    'content', artifact.content,
                    'created_at', artifact.created_at,
                    'updated_at', artifact.updated_at
                )
                FROM event_manager.project_artifact artifact
                JOIN event_manager.project project_row ON project_row.id = artifact.project_id
                WHERE artifact.project_id = ?::uuid
                  AND project_row.customer_id = ?::uuid
                  AND artifact.surface_id = ?::uuid AND project_row.status = 'ACTIVE'
                """ + selector;

        try (Connection connection = ConnectionPool.getPostgresConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, projectId);
            statement.setString(2, customerId);
            statement.setString(3, surfaceId);
            statement.setString(4, artifactId != null ? artifactId : artifactType);
            if (artifactId == null && version != null) {
                statement.setInt(5, version);
            }
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new SQLException("Foundry artifact not found");
                }
                return JsonUtils.getGson().fromJson(resultSet.getString(1), JsonObject.class);
            }
        }
    }

    private static String optionalText(JsonObject params, String key) {
        if (params == null || !params.has(key) || params.get(key).isJsonNull()) {
            return null;
        }
        String value = params.get(key).getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    private String redactCustomerServers(String data) {
        JsonElement element = com.google.gson.JsonParser.parseString(data == null || data.isBlank() ? "[]" : data);
        JsonArray servers = element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
        for (JsonElement serverElement : servers) {
            if (!serverElement.isJsonObject()) {
                continue;
            }
            JsonObject server = serverElement.getAsJsonObject();
            ServerHelper.redactCustomerServer(server);
        }
        return servers.toString();
    }

    private String getSupportedServersWithProperties(ServiceCall serviceCall) throws SQLException {
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT COALESCE(
                         jsonb_agg(
                             jsonb_build_object(
                                 'id', ss.id,
                                 'name', ss.name,
                                 'icon', ss.icon,
                                 'type', ss.type,
                                 'properties', COALESCE(props.properties, '[]'::jsonb)
                             )
                             ORDER BY ss.id
                         ),
                         '[]'::jsonb
                     )
                     FROM connector.supported_servers ss
                     LEFT JOIN LATERAL (
                         SELECT jsonb_agg(
                             jsonb_build_object(
                                 'id', ssp.id,
                                 'supported_server_id', ssp.supported_server_id,
                                 'property_key', ssp.property_key,
                                 'display_name', ssp.display_name,
                                 'default_value', ssp.default_value,
                                 'is_required', ssp.is_required,
                                 'order_id', ssp.order_id,
                                 'is_protected', ssp.is_protected
                             )
                             ORDER BY ssp.order_id NULLS LAST, ssp.id
                         ) AS properties
                         FROM connector.supported_server_properties ssp
                         WHERE ssp.supported_server_id = ss.id
                     ) props ON true
                     WHERE ss.show_in_console = true
                     """)) {
            return executeJsonArray(ps);
        }
    }

    private String getCustomerServers(ServiceCall serviceCall) throws SQLException {
        String customerId = requireStringParam(serviceCall, "customer_id");
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT COALESCE(
                         jsonb_agg(
                             jsonb_build_object(
                                 'id', cs.id,
                                 'name', cs.name,
                                 'type', ss.type,
                                 'server_type', ss.name,
                                 'connection_details', COALESCE(cs.connection_properties, '{}'::jsonb),
                                 'additional_properties', '{}'::jsonb,
                                 'updated_at', cs.updated_at,
                                 'created_at', cs.created_at,
                                 'supported_server_id', cs.supported_server_id
                             )
                             ORDER BY cs.updated_at DESC NULLS LAST, cs.id DESC
                         ),
                         '[]'::jsonb
                     )
                     FROM connector.customer_server cs
                     JOIN connector.supported_servers ss
                       ON ss.id = cs.supported_server_id
                     WHERE cs.customer_id = ?::uuid
                     """)) {
            ps.setString(1, customerId);
            return executeJsonArray(ps);
        }
    }

    private String getServerStrategies(ServiceCall serviceCall) throws SQLException {
        Integer supportedServerId = optionalInt(serviceCall.getParams(), "supported_server_id");
        String strategyType = optionalString(serviceCall.getParams(), "type", "strategy_type");
        StringBuilder sql = new StringBuilder("""
                SELECT COALESCE(
                    jsonb_agg(
                        jsonb_build_object(
                            'id', id,
                            'name', name,
                            'path', path,
                            'type', type,
                            'is_default', is_default,
                            'supported_server_id', supported_server_id
                        )
                        ORDER BY supported_server_id, type, is_default DESC, id
                    ),
                    '[]'::jsonb
                )
                FROM connector.server_strategies
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (supportedServerId != null) {
            sql.append(" AND supported_server_id = ? ");
            args.add(supportedServerId);
        }
        if (strategyType != null && !strategyType.isBlank()) {
            sql.append(" AND type = ? ");
            args.add(strategyType);
        }

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            bind(ps, args);
            return executeJsonArray(ps);
        }
    }

    private String executeJsonArray(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || rs.getString(1) == null) {
                return "[]";
            }
            return rs.getString(1);
        }
    }

    private void bind(PreparedStatement ps, List<Object> args) throws SQLException {
        for (int i = 0; i < args.size(); i++) {
            Object value = args.get(i);
            if (value instanceof Integer intValue) {
                ps.setInt(i + 1, intValue);
            } else {
                ps.setString(i + 1, Objects.toString(value, null));
            }
        }
    }

    private Integer optionalInt(JsonObject params, String key) {
        if (params == null || key == null || !params.has(key) || params.get(key).isJsonNull()) {
            return null;
        }
        return params.get(key).getAsInt();
    }

    private String optionalString(JsonObject params, String... keys) {
        if (params == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (params.has(key) && !params.get(key).isJsonNull()) {
                return params.get(key).getAsString();
            }
        }
        return null;
    }

    private String getServerResources(ServiceCall serviceCall) throws SQLException {
        JsonObject serverJson = resolveServerJson(serviceCall);
        ClassLoader originalCL = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
            try (IOServer server = PipelineMetadataUtils.deserializeServer(serverJson, null, true)) {
                server.init();
                JsonArray resources = new JsonArray();
                java.util.Set<String> occupied = new java.util.HashSet<>();
                if (server instanceof com.everyarrow.dittoe.io.database.servers.postgresql.PostgreSQLServer
                        && serviceCall.getParams().has("customer_server_id")) {
                    try (Connection metadata = ConnectionPool.getPostgresConnection()) {
                        for (var table : com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.occupiedTables(
                                metadata, requireStringParam(serviceCall, "customer_id"),
                                serviceCall.getParams().get("customer_server_id").getAsInt())) {
                            occupied.add(table.qualifiedName());
                        }
                    }
                }
                for (Resource resource : server.getResources()) {
                    if (occupied.contains(resource.getResourceProperties().get("schema") + "." + resource.getResourceName())) {
                        resource.getResourceProperties().put("foundryOwner", "another API surface");
                    }
                    resources.add(PipelineMetadataUtils.serializeResource(resource, false));
                }
                return resources.toString();
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            Thread.currentThread().setContextClassLoader(originalCL);
        }
    }

    private String getResourceFields(ServiceCall serviceCall) throws SQLException {
        JsonObject serverJson = resolveServerJson(serviceCall);
        JsonObject resourceJson = serviceCall.getParams().get("resource").getAsJsonObject().deepCopy();
        if (!resourceJson.has("server")) {
            resourceJson.add("server", serverJson);
        }
        ClassLoader originalCL = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
            try (IOServer server = PipelineMetadataUtils.deserializeServer(serverJson, null, true)) {
                server.init();
                Resource resource = PipelineMetadataUtils.deserializeResource(resourceJson, true);
                Map<String, List<Field>> fields = server.getResourcesFields(List.of(resource));
                logger.info("[getResourceFields] resourceName='{}' mapKeys={}", resource.getResourceName(), fields.keySet());
                List<Field> resourceFields = fields.get(resource.getResourceName());
                if (resourceFields == null && !fields.isEmpty()) {
                    resourceFields = fields.values().iterator().next();
                    logger.info("[getResourceFields] key mismatch — falling back to first entry");
                }
                JsonArray fieldsJson = PipelineMetadataUtils.serializeFields(resourceFields, true);
                return fieldsJson.toString();
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            Thread.currentThread().setContextClassLoader(originalCL);
        }
    }

    private JsonObject resolveServerJson(ServiceCall serviceCall) throws SQLException {
        JsonObject params = serviceCall.getParams();
        if (params.has("customer_server_id") && !params.get("customer_server_id").isJsonNull()) {
            return loadOwnedCustomerServerJson(
                    params.get("customer_server_id").getAsInt(),
                    requireStringParam(serviceCall, "customer_id"));
        }

        JsonObject serverJson = params.get("server").getAsJsonObject();
        FoundryConnectionPolicy.validateServerJson(serverJson);
        return serverJson;
    }

    private JsonObject loadOwnedCustomerServerJson(int customerServerId, String customerId) throws SQLException {
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT jsonb_build_object(
                         'id', cs.id,
                         'name', cs.name,
                         'type', ss.type,
                         'connectionDetails',
                         cs.connection_properties || jsonb_build_object(
                             lower(ss.type) || 'Type', ss.name || 'Server'
                         ),
                         'additionalProperties', '{}'::jsonb
                     )
                     FROM connector.customer_server cs
                     JOIN connector.supported_servers ss ON ss.id = cs.supported_server_id
                     WHERE cs.id = ? AND cs.customer_id = ?::uuid
                     """)) {
            ps.setInt(1, customerServerId);
            ps.setString(2, customerId);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) {
                throw new SQLException("Customer server not found: " + customerServerId);
            }
            JsonObject serverJson = JsonUtils.getGson().fromJson(rs.getString(1), JsonObject.class);
            ServerHelper.decryptConnectionDetails(serverJson.getAsJsonObject("connectionDetails"));
            FoundryConnectionPolicy.validateServerJson(serverJson);
            return serverJson;
        }
    }

    private String getApiKeys(ServiceCall serviceCall) throws Exception {
        ServiceCall sc = newServiceCall(
                serviceCall,
                serviceCall.getParams(),
                "security.access_control.api_key_list_by_principal");
        return engine.execute(sc).getBody().toString();
    }

}
