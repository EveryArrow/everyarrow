package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.utility.metadata.MetadataRepositoryException;
import com.everyarrow.dittoe.utility.metadata.PipelineMetadataUtils;
import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.console.EveryArrowConsolePlugin;
import com.everyarrow.eventengine.plugins.console.model.PerchHelper;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.aws.KmsCryptoHelper;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.json.JsonUtils;
import com.everyarrow.utilities.security.CryptoUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.everyarrow.dittoe.schema.PipelineMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

import static com.everyarrow.utilities.json.JsonUtils.existsAndNotNull;

/**
 * Console-specific database helper routed entirely through engine.execute().
 * No direct JDBC — all calls go through the engine's service registry.
 */
public class PostgresHelper {
    private static final Logger logger = LoggerFactory.getLogger(PostgresHelper.class);
    private static final String CONNECTOR = ConsoleServiceContracts.CONNECTOR + ".";
    private static final String PIPELINE = ConsoleServiceContracts.PIPELINE + ".";
    private static final String AES_GCM_PREFIX = "AESGCM[";
    private static final String ENCRYPTED_VALUE_SUFFIX = "]";
    private static final List<String> REQUIRED_PMD_PROTECTED_KEYS =
            List.of(
                    "host",
                    "username",
                    "user",
                    "password",
                    "token",
                    "api_key",
                    "apikey",
                    "secret",
                    "client_secret",
                    "clientsecret",
                    "access_key",
                    "accesskey",
                    "secret_key",
                    "secretkey",
                    "private_key",
                    "privatekey",
                    "credentials",
                    "gcscredentialsjson",
                    "s3accesskey",
                    "s3secretkey");
    private final Engine engine;

    public PostgresHelper(Engine engine) {
        this.engine = engine;
    }

    // -- Engine dispatch -----------------------------------------------------------

    private JsonObject engineExecute(String serviceType, JsonObject params) {
        try {
            ServiceCall call = new ServiceCall(engine);
            call.setType(serviceType);
            call.setParams(params != null ? params : new JsonObject());
            ServiceCallResponse response = engine.execute(call);
            return response.getBodyAsObject() != null ? response.getBodyAsObject() : new JsonObject();
        } catch (Exception e) {
            throw new ServiceCallHandlerException(e);
        }
    }

    private JsonObject perchExecute(ServiceCall serviceCall, String methodName, JsonObject params) {
        try {
            JsonObject result = new PerchHelper().executeObject(serviceCall, methodName, params);
            if (result.has("error") && !result.get("error").isJsonNull()) {
                throw new ServiceCallHandlerException(
                        "Perch service " + methodName + " failed: " + result.get("error").getAsString());
            }
            return result;
        } catch (Exception e) {
            throw new ServiceCallHandlerException(e);
        }
    }

    // -- Service-call audit logging ------------------------------------------------

    public void createServiceCall(ServiceCall serviceCall) {
        logger.info("Skipping legacy service call audit log for {}", serviceCall.getType());
    }

    public void updateServiceCall(ServiceCall serviceCall) {
        logger.info("Skipping legacy service call audit update for {}", serviceCall.getType());
    }

    // -- Generic tap procedure call ------------------------------------------------

    /**
     * Calls {@code pipeline.{serviceCall.getType()}(params)} via the engine.
     * Returns the engine response body directly as a {@link JsonObject}.
     * If the stored procedure returns a JSON array, it is wrapped in {@code {"data": [...]}}.
     */
    public JsonObject process(ServiceCall serviceCall) {
        return engineExecute(PIPELINE + serviceCall.getType(), serviceCall.getParams());
    }

    public JsonObject createPipelineMetadataGroupRecord(ServiceCall serviceCall) {
        JsonObject params = serviceCall.getParams();
        String customerId = getRequiredString(params, "customer_id");
        String projectId = getRequiredString(params, "project_id");
        String groupName = getRequiredString(params, "name");
        String groupId = UUID.randomUUID().toString();
        String instrumentUnitId = getRequiredString(params, "instrument_unit_id");
        boolean isCreatedBySystem = params.has("is_created_by_system")
                && !params.get("is_created_by_system").isJsonNull()
                && params.get("is_created_by_system").getAsBoolean();
        String description = getOptionalString(params, "description");
        int sourceServerId = params.get("source_server_id").getAsInt();
        int targetServerId = params.get("target_server_id").getAsInt();
        JsonArray pipelineMetadataList = params.getAsJsonArray("pipeline_metadata_list");

        if (pipelineMetadataList == null || pipelineMetadataList.isEmpty()) {
            throw new ServiceCallHandlerException("pipeline_metadata_list is required");
        }

        try (java.sql.Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection()) {
            connection.setAutoCommit(false);
            java.sql.Timestamp now = new java.sql.Timestamp(System.currentTimeMillis());

            try (java.sql.PreparedStatement groupInsert = connection.prepareStatement("""
                    INSERT INTO pipeline.pipeline_metadata_group
                        (id, name, description, customer_id, project_id, created_at, updated_at, is_created_by_system, instrument_unit_id)
                    VALUES
                        (?::uuid, ?, ?, ?::uuid, ?::uuid, ?, ?, ?, ?::uuid)
                    """);
                 java.sql.PreparedStatement pipelineInsert = connection.prepareStatement("""
                    INSERT INTO pipeline.pipeline_metadata
                        (id, customer_id, project_id, name, created_at, updated_at, pipeline_metadata, source_server_id, target_server_id)
                    VALUES
                        (?::uuid, ?::uuid, ?::uuid, ?, ?, ?, ?::json, ?, ?)
                    """);
                 java.sql.PreparedStatement mappingInsert = connection.prepareStatement("""
                    INSERT INTO pipeline.pipeline_metadata_group_mapping
                        (group_id, id, project_id, updated_at, is_deleted)
                    VALUES
                        (?::uuid, ?::uuid, ?::uuid, ?, false)
                    """);
                 java.sql.PreparedStatement statusInsert = connection.prepareStatement("""
                    INSERT INTO pipeline.pipeline_metadata_status
                        (group_id, pmd_id, status, started_by_id, retry_count)
                    VALUES
                        (?::uuid, ?::uuid, 'PENDING', ?::uuid, 0)
                    ON CONFLICT (pmd_id, group_id) DO NOTHING
                    """);
                 java.sql.PreparedStatement dependencyInsert = connection.prepareStatement("""
                    INSERT INTO pipeline.pipeline_metadata_dependency
                        (group_id, id, depends_on_id, run_on_errors, updated_at, is_deleted)
                    VALUES
                        (?::uuid, ?::uuid, ?::uuid, false, ?, false)
                    ON CONFLICT (group_id, id, depends_on_id) DO NOTHING
                    """)) {
                groupInsert.setString(1, groupId);
                groupInsert.setString(2, groupName);
                groupInsert.setString(3, description);
                groupInsert.setString(4, customerId);
                groupInsert.setString(5, projectId);
                groupInsert.setTimestamp(6, now);
                groupInsert.setTimestamp(7, now);
                groupInsert.setBoolean(8, isCreatedBySystem);
                groupInsert.setString(9, instrumentUnitId);
                groupInsert.executeUpdate();

                Map<String, String> pipelineIdsByName = new HashMap<>();
                for (JsonElement element : pipelineMetadataList) {
                    JsonObject pipelineMetadataRow = element.getAsJsonObject();
                    String pipelineId = resolvePipelineId(pipelineMetadataRow);
                    pipelineMetadataRow.addProperty("id", pipelineId);

                    String pipelineName = pipelineMetadataRow.has("shortName") && !pipelineMetadataRow.get("shortName").isJsonNull()
                            ? pipelineMetadataRow.get("shortName").getAsString()
                            : pipelineMetadataRow.has("name") && !pipelineMetadataRow.get("name").isJsonNull()
                                    ? pipelineMetadataRow.get("name").getAsString()
                                    : pipelineId;
                    pipelineIdsByName.put(pipelineName, pipelineId);

                    pipelineInsert.setString(1, pipelineId);
                    pipelineInsert.setString(2, customerId);
                    pipelineInsert.setString(3, projectId);
                    pipelineInsert.setString(4, pipelineName);
                    pipelineInsert.setTimestamp(5, now);
                    pipelineInsert.setTimestamp(6, now);
                    pipelineInsert.setString(7, pipelineMetadataRow.toString());
                    pipelineInsert.setInt(8, sourceServerId);
                    pipelineInsert.setInt(9, targetServerId);
                    pipelineInsert.addBatch();

                    mappingInsert.setString(1, groupId);
                    mappingInsert.setString(2, pipelineId);
                    mappingInsert.setString(3, projectId);
                    mappingInsert.setTimestamp(4, now);
                    mappingInsert.addBatch();

                    statusInsert.setString(1, groupId);
                    statusInsert.setString(2, pipelineId);
                    statusInsert.setString(3, getOptionalString(params, "principalId"));
                    statusInsert.addBatch();
                }

                pipelineInsert.executeBatch();
                mappingInsert.executeBatch();
                statusInsert.executeBatch();

                JsonObject dependencies = params.has("dependencies") && params.get("dependencies").isJsonObject()
                        ? params.getAsJsonObject("dependencies")
                        : new JsonObject();
                for (Map.Entry<String, JsonElement> entry : dependencies.entrySet()) {
                    String pipelineId = pipelineIdsByName.get(entry.getKey());
                    if (pipelineId == null || !entry.getValue().isJsonArray()) {
                        continue;
                    }

                    for (JsonElement dependencyNameElement : entry.getValue().getAsJsonArray()) {
                        String dependencyId = pipelineIdsByName.get(dependencyNameElement.getAsString());
                        if (dependencyId == null || dependencyId.equals(pipelineId)) {
                            continue;
                        }

                        dependencyInsert.setString(1, groupId);
                        dependencyInsert.setString(2, pipelineId);
                        dependencyInsert.setString(3, dependencyId);
                        dependencyInsert.setTimestamp(4, now);
                        dependencyInsert.addBatch();
                    }
                }
                dependencyInsert.executeBatch();
                if (params.has("_wizard_operation_id")) {
                    String operationId = params.get("_wizard_operation_id").getAsString();
                    int updated = WizardOperationRepository.finish(connection, customerId, operationId,
                            WizardOperationRepository.completion(operationId, true, groupId));
                    if (updated != 1) throw new IllegalStateException("Save receipt was not pending; transaction rolled back");
                }
                connection.commit();
            } catch (Exception e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }

            JsonObject result = new JsonObject();
            result.addProperty("status", "success");
            result.addProperty("id", groupId);
            return result;
        } catch (Exception e) {
            throw new ServiceCallHandlerException(e);
        }
    }

    static String resolvePipelineId(JsonObject pipelineMetadata) {
        if (pipelineMetadata.has("id") && !pipelineMetadata.get("id").isJsonNull()) {
            String id = pipelineMetadata.get("id").getAsString().trim();
            if (!id.isEmpty()) {
                return id;
            }
        }
        return UUID.randomUUID().toString();
    }

    // -- Protected field lookup (for encrypt/decrypt) ------------------------------

    public static List<String> getProtectedFields(int supportedServerId) {
        Engine eng = EveryArrowConsolePlugin.getEngine();
        JsonObject params = new JsonObject();
        params.addProperty("supported_server_id", supportedServerId);

        ServiceCall call = new ServiceCall();
        call.setType(CONNECTOR + "get_protected_fields");
        call.setParams(params);
        try {
            ServiceCallResponse response = eng.execute(call);
            JsonObject result = response.getBodyAsObject() != null ? response.getBodyAsObject() : new JsonObject();

            // Result is {"data": ["field1","field2",...]}  or the array directly
            JsonArray arr;
            if (result.has("data") && result.get("data").isJsonArray()) {
                arr = result.getAsJsonArray("data");
            } else if (result.isJsonObject() && result.entrySet().isEmpty()) {
                return new ArrayList<>();
            } else {
                // Try to parse the whole thing as array
                arr = new JsonArray();
            }

            List<String> fields = new ArrayList<>();
            for (JsonElement el : arr) {
                fields.add(el.getAsString());
            }
            return fields;
        } catch (Exception e) {
            throw new ServiceCallHandlerException(e);
        }
    }

    // -- Pipeline metadata ---------------------------------------------------------

    public PipelineMetadata getDeserializedPipelineMetadata(
            String pipelineMetadataId,
            String customerId,
            String projectId)
            throws MetadataRepositoryException {
        ServiceCall getPipelineMetadata = new ServiceCall();
        JsonObject params = new JsonObject();
        params.addProperty("id", pipelineMetadataId);
        params.addProperty("customer_id", customerId);
        params.addProperty("project_id", projectId);
        getPipelineMetadata.setParams(params);
        getPipelineMetadata.setType("get_pipeline_metadata");

        JsonObject pipelineMetadataResponse = this.getPipelineMetadata(getPipelineMetadata);
        JsonObject pipelineMetadataJson = pipelineMetadataResponse.get("pipeline_metadata").getAsJsonObject();

        return PipelineMetadataUtils.deSerializePipelineMetadata(pipelineMetadataJson);
    }

    public JsonObject getPipelineMetadata(ServiceCall serviceCall) {
        String pipelineMetadataId = getRequiredString(serviceCall.getParams(), "id");
        String customerId = getRequiredString(serviceCall.getParams(), "customer_id");
        String projectId = getRequiredString(serviceCall.getParams(), "project_id");

        try (java.sql.Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             java.sql.PreparedStatement preparedStatement = connection.prepareStatement("""
                     SELECT jsonb_build_object(
                         'id', pm.id,
                         'customer_id', pm.customer_id,
                         'project_id', pm.project_id,
                         'name', pm.name,
                         'created_at', pm.created_at,
                         'updated_at', pm.updated_at,
                         'pipeline_metadata',
                             jsonb_set(
                                 jsonb_set(
                                     jsonb_set(
                                         jsonb_set(
                                             pm.pipeline_metadata::jsonb,
                                             '{sourceResourceToProcess,server}',
                                             jsonb_build_object(
                                                 'id', scs.id,
                                                 'name', scs.name,
                                                 'type', sss.type,
                                                 'connectionDetails',
                                                 COALESCE(scs.connection_properties, '{}'::jsonb)
                                                   || jsonb_build_object(
                                                        lower(sss.type) || 'Type',
                                                        regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                                                      ),
                                                 'additionalProperties', '{}'::jsonb
                                             ),
                                             true
                                         ),
                                         '{sourceResourceToProcess,serverType}',
                                         jsonb_build_object('id', sss.id, 'name', sss.name),
                                         true
                                     ),
                                     '{targetResourceToProcess,server}',
                                     jsonb_build_object(
                                         'id', tcs.id,
                                         'name', tcs.name,
                                         'type', tss.type,
                                         'connectionDetails',
                                         COALESCE(tcs.connection_properties, '{}'::jsonb)
                                           || jsonb_build_object(
                                                lower(tss.type) || 'Type',
                                                regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                                              ),
                                         'additionalProperties', '{}'::jsonb
                                     ),
                                     true
                                 ),
                                 '{targetResourceToProcess,serverType}',
                                 jsonb_build_object('id', tss.id, 'name', tss.name),
                                 true
                             ),
                         'source_supported_server_id', sss.id,
                         'target_supported_server_id', tss.id
                     )
                     FROM pipeline.pipeline_metadata pm
                     JOIN connector.customer_server scs ON pm.source_server_id = scs.id
                     JOIN connector.customer_server tcs ON pm.target_server_id = tcs.id
                     JOIN connector.supported_servers sss ON sss.id = scs.supported_server_id
                     JOIN connector.supported_servers tss ON tss.id = tcs.supported_server_id
                     WHERE pm.id = ?::uuid
                       AND pm.customer_id = ?::uuid
                       AND pm.project_id = ?::uuid
                     """)) {
            preparedStatement.setString(1, pipelineMetadataId);
            preparedStatement.setString(2, customerId);
            preparedStatement.setString(3, projectId);
            try (java.sql.ResultSet resultSet = preparedStatement.executeQuery()) {
                if (!resultSet.next() || resultSet.getString(1) == null) {
                    throw new ServiceCallHandlerException("No PipelineMetadata found against specified Id.");
                }
                JsonElement parsed = JsonParser.parseString(resultSet.getString(1));
                if (!parsed.isJsonObject()) {
                    throw new ServiceCallHandlerException(
                            "Pipeline metadata response missing pipeline_metadata object for service type: " + serviceCall.getType());
                }

                JsonObject serviceCallResponse = parsed.getAsJsonObject();
                JsonObject pipelineMetadata = extractPipelineMetadataObject(serviceCallResponse);
                if (pipelineMetadata == null) {
                    throw new ServiceCallHandlerException(
                            "Pipeline metadata response missing pipeline_metadata object for service type: " + serviceCall.getType());
                }

                int sourceSupportedServerId = serviceCallResponse.get("source_supported_server_id").getAsInt();
                int targetSupportedServerId = serviceCallResponse.get("target_supported_server_id").getAsInt();

                protectPipelineMetadata(
                        pipelineMetadata,
                        sourceSupportedServerId,
                        targetSupportedServerId,
                        false);
                serviceCallResponse.add("pipeline_metadata", pipelineMetadata);
                return serviceCallResponse;
            }
        } catch (ServiceCallHandlerException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceCallHandlerException(e);
        }
    }

    /**
     * Loads pipeline metadata only when the pipeline is actively mapped to the
     * requested orchestration. This supports authenticated realtime log rooms,
     * whose protocol carries the orchestration rather than a separate project ID.
     */
    public JsonObject getPipelineMetadataForGroup(
            String pipelineMetadataId,
            String pipelineMetadataGroupId,
            String customerId) {
        String projectId;
        try (java.sql.Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                     SELECT g.project_id::text
                     FROM pipeline.pipeline_metadata_group g
                     JOIN pipeline.pipeline_metadata_group_mapping m
                       ON m.group_id = g.id
                      AND m.project_id = g.project_id
                      AND m.id = ?::uuid
                      AND m.is_deleted = false
                     WHERE g.id = ?::uuid
                       AND g.customer_id = ?::uuid
                     ORDER BY m.updated_at DESC
                     LIMIT 1
                     """)) {
            statement.setString(1, pipelineMetadataId);
            statement.setString(2, pipelineMetadataGroupId);
            statement.setString(3, customerId);
            try (java.sql.ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new ServiceCallHandlerException(
                            "Pipeline metadata is not mapped to the requested orchestration.");
                }
                projectId = resultSet.getString(1);
            }
        } catch (ServiceCallHandlerException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceCallHandlerException(e);
        }

        ServiceCall call = new ServiceCall(engine);
        JsonObject params = new JsonObject();
        params.addProperty("id", pipelineMetadataId);
        params.addProperty("customer_id", customerId);
        params.addProperty("project_id", projectId);
        call.setType("get_pipeline_metadata");
        call.setParams(params);
        return getPipelineMetadata(call);
    }

    private JsonObject extractPipelineMetadataObject(JsonObject response) {
        if (response == null || !response.has("pipeline_metadata") || response.get("pipeline_metadata").isJsonNull()) {
            return null;
        }

        JsonElement pipelineMetadataElement = response.get("pipeline_metadata");
        if (pipelineMetadataElement.isJsonObject()) {
            return pipelineMetadataElement.getAsJsonObject();
        }

        if (pipelineMetadataElement.isJsonPrimitive()
                && pipelineMetadataElement.getAsJsonPrimitive().isString()) {
            try {
                JsonElement parsed = JsonParser.parseString(pipelineMetadataElement.getAsString());
                if (parsed.isJsonObject()) {
                    return parsed.getAsJsonObject();
                }
            } catch (Exception ignored) {
                return null;
            }
        }

        return null;
    }

    private JsonObject unwrapPipelineMetadataResponse(JsonObject response) {
        if (response == null) {
            return null;
        }
        if (response.has("pipeline_metadata") && response.get("pipeline_metadata").isJsonObject()) {
            return response;
        }
        if (!response.has("data") || response.get("data").isJsonNull()) {
            return response;
        }

        JsonElement data = response.get("data");
        if (data.isJsonObject()) {
            JsonObject object = data.getAsJsonObject();
            return object.has("pipeline_metadata") ? object : response;
        }
        if (data.isJsonPrimitive() && data.getAsJsonPrimitive().isString()) {
            try {
                JsonElement parsed = JsonParser.parseString(data.getAsString());
                if (parsed.isJsonObject()) {
                    JsonObject object = parsed.getAsJsonObject();
                    return object.has("pipeline_metadata") ? object : response;
                }
            } catch (Exception ignored) {
                return response;
            }
        }
        return response;
    }

    static void protectPipelineMetadata(JsonObject pipelineMetadata,
                                        int sourceSupportedServerId,
                                        int targetSupportedServerId,
                                        boolean encrypt) {
        Set<String> protectedKeys = new LinkedHashSet<>(REQUIRED_PMD_PROTECTED_KEYS);
        protectedKeys.addAll(getProtectedFields(sourceSupportedServerId));
        protectedKeys.addAll(getProtectedFields(targetSupportedServerId));
        protectPipelineMetadata(
                pipelineMetadata,
                encryptionKey(),
                protectedKeys,
                encrypt);
    }

    static void protectPipelineMetadata(JsonObject pipelineMetadata,
                                        String encodedEncryptionKey,
                                        Collection<String> protectedKeys,
                                        boolean encrypt) {
        protectPipelineMetadata(
                pipelineMetadata,
                encodedEncryptionKey,
                protectedKeys,
                encrypt,
                isLocalRuntime());
    }

    static void protectPipelineMetadata(JsonObject pipelineMetadata,
                                        String encodedEncryptionKey,
                                        Collection<String> protectedKeys,
                                        boolean encrypt,
                                        boolean allowPlaintextProtectedValues) {
        if (pipelineMetadata == null) {
            throw new ServiceCallHandlerException("Pipeline metadata is required for encryption");
        }
        if (encodedEncryptionKey == null || encodedEncryptionKey.isBlank()) {
            throw new ServiceCallHandlerException(
                    "Missing PMD encryption configuration. Set SECRET_KEY or MASTER_SECRET_KEY.");
        }

        Set<String> normalizedKeys = new LinkedHashSet<>(REQUIRED_PMD_PROTECTED_KEYS);
        if (protectedKeys != null) {
            protectedKeys.stream()
                    .filter(Objects::nonNull)
                    .map(key -> key.toLowerCase(Locale.ROOT))
                    .forEach(normalizedKeys::add);
        }
        var encryptionKey = CryptoUtils.createKeyFromString(encodedEncryptionKey);
        transformProtectedValues(
                pipelineMetadata,
                normalizedKeys,
                value -> {
                    if (encrypt) {
                        return AES_GCM_PREFIX
                                + CryptoUtils.encrypt(value, encryptionKey)
                                + ENCRYPTED_VALUE_SUFFIX;
                    }
                    if (KmsCryptoHelper.isEncrypted(value)) {
                        return KmsCryptoHelper.decrypt(value);
                    }
                    boolean enveloped = value.startsWith(AES_GCM_PREFIX)
                            && value.endsWith(ENCRYPTED_VALUE_SUFFIX);
                    String encryptedValue = enveloped
                            ? value.substring(AES_GCM_PREFIX.length(), value.length() - 1)
                            : value;
                    try {
                        return CryptoUtils.decrypt(encryptedValue, encryptionKey);
                    } catch (RuntimeException error) {
                        if (allowPlaintextProtectedValues && !enveloped) {
                            logger.trace(
                                    "Leaving an unencrypted protected PMD value unchanged in local runtime mode");
                            return value;
                        }
                        throw error;
                    }
                });
    }

    private static boolean isLocalRuntime() {
        return "local".equalsIgnoreCase(
                Environment.getInstance().get("EA_PERCH_RUNTIME_ENV", ""));
    }

    public void decryptServer(JsonObject server, int supportedServerId) {
        JsonObject resource = new JsonObject();
        resource.add("server", server);
        JsonObject pipelineMetadata = new JsonObject();
        pipelineMetadata.add("sourceResourceToProcess", resource);
        protectPipelineMetadata(
                pipelineMetadata,
                encryptionKey(),
                getProtectedFields(supportedServerId),
                false);
    }

    private static void transformProtectedValues(JsonObject pipelineMetadata,
                                                 Set<String> protectedKeys,
                                                 java.util.function.UnaryOperator<String> transformer) {
        if (pipelineMetadata.has("behaviors") && pipelineMetadata.get("behaviors").isJsonArray()) {
            pipelineMetadata.getAsJsonArray("behaviors").forEach(behaviorElement -> {
                if (behaviorElement.isJsonObject()) {
                    JsonObject behavior = behaviorElement.getAsJsonObject();
                    transformProtectedProperties(behavior.get("properties"), protectedKeys, transformer);
                }
            });
        }

        transformProtectedProperties(pipelineMetadata.get("globalProperties"), protectedKeys, transformer);

        List.of("sourceResourceToProcess", "targetResourceToProcess").forEach(resourceName -> {
            JsonObject resource = getObject(pipelineMetadata, resourceName);
            JsonObject server = getObject(resource, "server");
            if (server != null) {
                transformProtectedProperties(server.get("connectionDetails"), protectedKeys, transformer);
            }
        });
    }

    private static void transformProtectedProperties(JsonElement propertiesElement,
                                                     Set<String> protectedKeys,
                                                     java.util.function.UnaryOperator<String> transformer) {
        if (propertiesElement == null || !propertiesElement.isJsonObject()) {
            return;
        }

        transformProtectedObject(propertiesElement.getAsJsonObject(), false, protectedKeys, transformer);
    }

    private static void transformProtectedObject(JsonObject object,
                                                 boolean protectedBranch,
                                                 Set<String> protectedKeys,
                                                 java.util.function.UnaryOperator<String> transformer) {
        for (String key : new ArrayList<>(object.keySet())) {
            JsonElement value = object.get(key);
            boolean protectValue = protectedBranch || protectedKeys.contains(key.toLowerCase(Locale.ROOT));
            if (value != null && value.isJsonPrimitive()
                    && value.getAsJsonPrimitive().isString()
                    && protectValue) {
                object.addProperty(key, transformer.apply(value.getAsString()));
            } else if (value != null && value.isJsonObject()) {
                transformProtectedObject(value.getAsJsonObject(), protectValue, protectedKeys, transformer);
            } else if (value != null && value.isJsonArray()) {
                transformProtectedArray(value.getAsJsonArray(), protectValue, protectedKeys, transformer);
            }
        }
    }

    private static void transformProtectedArray(JsonArray array,
                                                boolean protectedBranch,
                                                Set<String> protectedKeys,
                                                java.util.function.UnaryOperator<String> transformer) {
        for (int index = 0; index < array.size(); index++) {
            JsonElement value = array.get(index);
            if (value.isJsonPrimitive()
                    && value.getAsJsonPrimitive().isString()
                    && protectedBranch) {
                array.set(index, new com.google.gson.JsonPrimitive(transformer.apply(value.getAsString())));
            } else if (value.isJsonObject()) {
                transformProtectedObject(value.getAsJsonObject(), protectedBranch, protectedKeys, transformer);
            } else if (value.isJsonArray()) {
                transformProtectedArray(value.getAsJsonArray(), protectedBranch, protectedKeys, transformer);
            }
        }
    }

    private static JsonObject getObject(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) {
            return null;
        }
        return parent.getAsJsonObject(key);
    }

    private static String encryptionKey() {
        String secretKey = Environment.getInstance().get("SECRET_KEY");
        if (secretKey == null || secretKey.isBlank()) {
            secretKey = Environment.getInstance().get("MASTER_SECRET_KEY");
        }
        return secretKey;
    }

    public JsonObject createPipelineMetadata(ServiceCall serviceCall) {
        JsonObject pipelineMetadata = serviceCall.getParams().get("pipeline_metadata").getAsJsonObject();
        JsonArray behaviors = pipelineMetadata.getAsJsonArray("behaviors");
        HashSet<String> behaviorList = new HashSet<>();
        List<String> requiredBehaviors = Arrays.asList("SourceRetrieval", "TargetInsertUpdate");

        for (int i = 0; i < behaviors.size(); ++i) {
            behaviorList.add(behaviors.get(i).getAsJsonObject().get("behaviorType").getAsString());
        }

        if (behaviorList.containsAll(requiredBehaviors))
            return this.process(serviceCall);

        throw new ServiceCallHandlerException("Missing behaviors");
    }

    public JsonObject updatePipelineMetadata(ServiceCall serviceCall) {
        JsonObject pipelineMetadata = serviceCall.getParams().get("pipeline_metadata").getAsJsonObject();
        JsonArray behaviors = pipelineMetadata.getAsJsonArray("behaviors");
        HashSet<String> behaviorList = new HashSet<>();
        List<String> requiredBehaviors = new ArrayList<>(Arrays.asList("SourceRetrieval", "TargetInsertUpdate"));

        for (int i = 0; i < behaviors.size(); ++i) {
            behaviorList.add(behaviors.get(i).getAsJsonObject().get("behaviorType").getAsString());
        }

        if (behaviorList.containsAll(requiredBehaviors))
            return this.process(serviceCall);

        throw new ServiceCallHandlerException("Missing behaviors");
    }

    // -- Pipeline group execution DAG ----------------------------------------------

    public String getPipelineGroupExecutionDAG(ServiceCall serviceCall, Engine engine) throws Exception {
        String customerId = serviceCall.getParams().get("customer_id").getAsString();
        String projectId = getRequiredString(serviceCall.getParams(), "project_id");
        String groupId = serviceCall.getParams().get("groupId").getAsString();
        String executionId = serviceCall.getParams().get("executionId").getAsString();

        // Get dependencies via engine
        JsonObject depParams = new JsonObject();
        depParams.addProperty("customer_id", customerId);
        depParams.addProperty("id", groupId);
        depParams.addProperty("project_id", projectId);
        depParams.addProperty("include_pipeline_metadata", "full");
        JsonObject dependencies = engineExecute(PIPELINE + "get_pipeline_metadata_group", depParams);

        // Build instrument unit mapping directly from the pipeline metadata.
        // New orchestrations already persist the Perch jobId in the
        // Instrumentation behavior, so we no longer need the removed
        // perch.get_jobs registry function.
        JsonObject instrumentMapping = buildInstrumentUnitMappingFromDependencies(dependencies);

        // The executionId from the dropdown IS a group execution ID.
        // Fetch its start_time, then get all child job executions by parent_id.
        // This matches the old console-service pattern.
        String groupExecutionId = executionId;

        // Get start_time from the group execution record
        JsonObject execFetchParams = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(executionId);
        execFetchParams.add("ids", ids);
        execFetchParams.addProperty("customer_id", customerId);
        JsonObject fetchedResult = perchExecute(serviceCall, "get_instrument_executions", execFetchParams);

        String startTime = "";
        if (fetchedResult.has("data") && fetchedResult.get("data").isJsonArray()
                && !fetchedResult.getAsJsonArray("data").isEmpty()) {
            JsonObject execRecord = fetchedResult.getAsJsonArray("data").get(0).getAsJsonObject();
            if (execRecord.has("start_time") && !execRecord.get("start_time").isJsonNull()) {
                startTime = execRecord.get("start_time").getAsString();
            } else if (execRecord.has("startTime") && !execRecord.get("startTime").isJsonNull()) {
                startTime = execRecord.get("startTime").getAsString();
            }
        }
        if (startTime.isEmpty()) {
            startTime = "1970-01-01 00:00:00";
        }

        // Fetch child job executions by their immutable execution relationship.
        // Pipeline metadata may reuse a job unit that belongs to an older group unit.
        JsonArray executions = new JsonArray();
        JsonObject childParams = instrumentExecutionLookupParams(serviceCall.getParams(), groupExecutionId);
        childParams.addProperty("customer_id", customerId);
        JsonObject childResult = perchExecute(serviceCall, "get_instrument_executions_by_parent_id", childParams);
        if (childResult.has("data") && childResult.get("data").isJsonArray()) {
            executions = childResult.getAsJsonArray("data");
        }

        Map<String, JsonObject> pipelineStatuses = getPipelineStatuses(groupId, groupExecutionId);

        return buildPipelineGroupExecutionDagArray(
                dependencies,
                executions,
                instrumentMapping,
                pipelineStatuses,
                groupExecutionId,
                startTime).toString();
    }

    private String extractGroupId(JsonObject result) {
        if (result.has("groupId")) return result.get("groupId").getAsString();
        if (result.has("group_id")) return result.get("group_id").getAsString();
        if (result.has("id")) return result.get("id").getAsString();
        if (result.has("data") && result.get("data").isJsonObject()) {
            JsonObject data = result.getAsJsonObject("data");
            if (data.has("groupId")) return data.get("groupId").getAsString();
            if (data.has("group_id")) return data.get("group_id").getAsString();
            if (data.has("id")) return data.get("id").getAsString();
        }
        throw new ServiceCallHandlerException("Could not extract group ID from response: " + result);
    }

    private JsonObject buildInstrumentUnitMappingFromDependencies(JsonObject dependencies) {
        JsonObject mapping = new JsonObject();
        if (dependencies == null || !dependencies.has("pipelineMetadataList")
                || !dependencies.get("pipelineMetadataList").isJsonArray()) {
            return mapping;
        }

        for (JsonElement element : dependencies.getAsJsonArray("pipelineMetadataList")) {
            if (!element.isJsonObject()) {
                continue;
            }

            JsonObject pipeline = element.getAsJsonObject();
            String shortName = getOptionalString(pipeline, "shortName");
            if (shortName == null) {
                shortName = getOptionalString(pipeline, "name");
            }
            if (shortName == null || !pipeline.has("behaviors") || !pipeline.get("behaviors").isJsonArray()) {
                continue;
            }

            for (JsonElement behaviorElement : pipeline.getAsJsonArray("behaviors")) {
                if (!behaviorElement.isJsonObject()) {
                    continue;
                }
                JsonObject behavior = behaviorElement.getAsJsonObject();
                if (!"Instrumentation".equals(getOptionalString(behavior, "behaviorType"))) {
                    continue;
                }
                if (!behavior.has("properties") || !behavior.get("properties").isJsonObject()) {
                    continue;
                }

                JsonObject properties = behavior.getAsJsonObject("properties");
                String jobId = getOptionalString(properties, "jobId");
                if (jobId == null) {
                    jobId = getOptionalString(properties, "job_id");
                }
                if (jobId != null) {
                    mapping.addProperty(shortName, jobId);
                }
                break;
            }
        }
        return mapping;
    }

    private JsonArray buildPipelineGroupExecutionDagArray(
            JsonObject dependencies,
            JsonArray executions,
            JsonObject instrumentMapping,
            Map<String, JsonObject> pipelineStatuses,
            String groupExecutionId,
            String groupExecutionStartTime) {
        JsonArray nodes = new JsonArray();
        Map<String, JsonArray> dependencyMap = buildDependencyMap(dependencies);
        JsonArray pipelineMetadataList = dependencies != null && dependencies.has("pipelineMetadataList")
                && dependencies.get("pipelineMetadataList").isJsonArray()
                ? dependencies.getAsJsonArray("pipelineMetadataList")
                : new JsonArray();

        for (JsonElement pipelineElement : pipelineMetadataList) {
            if (!pipelineElement.isJsonObject()) {
                continue;
            }

            JsonObject pipeline = pipelineElement.getAsJsonObject();
            String metadataId = getOptionalString(pipeline, "id");
            String label = getOptionalString(pipeline, "shortName");
            if (label == null) {
                label = getOptionalString(pipeline, "name");
            }
            if (metadataId == null || label == null) {
                continue;
            }

            String instrumentUnitId = instrumentMapping.has(label) && !instrumentMapping.get(label).isJsonNull()
                    ? instrumentMapping.get(label).getAsString()
                    : null;
            JsonObject execution = findExecutionForPipeline(executions, groupExecutionId, instrumentUnitId, groupExecutionStartTime);
            JsonObject pipelineStatus = pipelineStatuses.get(metadataId);

            JsonObject data = new JsonObject();
            data.addProperty("label", label);
            data.addProperty("group_execution_id", groupExecutionId);
            data.addProperty("metadata_id", metadataId);
            if (execution != null) {
                String executionId = getOptionalString(execution, "id");
                if (executionId != null) {
                    data.addProperty("execution_id", executionId);
                } else {
                    data.add("execution_id", null);
                }
            } else {
                String pipelineExecutionId = getOptionalString(pipelineStatus, "pipeline_execution_id");
                if (pipelineExecutionId != null) {
                    data.addProperty("execution_id", pipelineExecutionId);
                } else {
                    data.add("execution_id", null);
                }
            }
            String status = execution != null
                    ? resolveExecutionStatus(execution)
                    : getOptionalString(pipelineStatus, "status");
            data.addProperty("status", status != null ? status : "PENDING");
            data.addProperty("duration", durationMillis(execution));
            copyExecutionStatusFields(pipelineStatus, data);

            JsonObject node = new JsonObject();
            node.addProperty("id", metadataId);
            node.add("data", data);
            JsonArray nodeDependencies = dependencyMap.get(metadataId);
            if (nodeDependencies != null) {
                node.add("dependencies", nodeDependencies);
            }
            nodes.add(node);
        }

        return nodes;
    }

    private void copyExecutionStatusFields(JsonObject source, JsonObject target) {
        if (source == null) return;
        for (String key : List.of(
                "status_version", "provider", "instance_id", "last_heartbeat_at",
                "queued_at", "provisioning_at", "started_at", "finished_at",
                "failure_code", "failure_message", "summary_available",
                "summary_updated_at", "updated_at")) {
            if (source.has(key) && !source.get(key).isJsonNull()) {
                target.add(key, source.get(key).deepCopy());
            }
        }
    }

    private Map<String, JsonObject> getPipelineStatuses(String groupId, String groupExecutionId) {
        Map<String, JsonObject> statuses = new HashMap<>();
        try (java.sql.Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                     SELECT pmd_id,
                            status,
                            pipeline_execution_id,
                            status_version,
                            instance_provider AS provider,
                            instance_id,
                            last_heartbeat_at,
                            queued_at,
                            provisioning_at,
                            started_at,
                            finished_at,
                            failure_code,
                            failure_message,
                            summary_available,
                            summary_updated_at,
                            updated_at
                     FROM pipeline.pipeline_metadata_status
                     WHERE group_id = ?::uuid
                       AND group_execution_id = ?::uuid
                     """)) {
            statement.setString(1, groupId);
            statement.setString(2, groupExecutionId);
            try (java.sql.ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    JsonObject status = new JsonObject();
                    status.addProperty("status", resultSet.getString("status"));
                    String pipelineExecutionId = resultSet.getString("pipeline_execution_id");
                    if (pipelineExecutionId != null) {
                        status.addProperty("pipeline_execution_id", pipelineExecutionId);
                    }
                    copyNullableColumn(resultSet, status, "status_version");
                    copyNullableColumn(resultSet, status, "provider");
                    copyNullableColumn(resultSet, status, "instance_id");
                    copyNullableColumn(resultSet, status, "last_heartbeat_at");
                    copyNullableColumn(resultSet, status, "queued_at");
                    copyNullableColumn(resultSet, status, "provisioning_at");
                    copyNullableColumn(resultSet, status, "started_at");
                    copyNullableColumn(resultSet, status, "finished_at");
                    copyNullableColumn(resultSet, status, "failure_code");
                    copyNullableColumn(resultSet, status, "failure_message");
                    copyNullableColumn(resultSet, status, "summary_available");
                    copyNullableColumn(resultSet, status, "summary_updated_at");
                    copyNullableColumn(resultSet, status, "updated_at");
                    statuses.put(resultSet.getString("pmd_id"), status);
                }
            }
        } catch (Exception e) {
            logger.warn("Unable to load pipeline statuses for group execution {}", groupExecutionId, e);
        }
        return statuses;
    }

    private void copyNullableColumn(ResultSet resultSet, JsonObject target, String column) throws SQLException {
        Object value = resultSet.getObject(column);
        if (value instanceof Boolean bool) {
            target.addProperty(column, bool);
        } else if (value instanceof Number number) {
            target.addProperty(column, number);
        } else if (value != null) {
            target.addProperty(column, value.toString());
        }
    }

    private Map<String, JsonArray> buildDependencyMap(JsonObject dependencies) {
        Map<String, JsonArray> dependencyMap = new LinkedHashMap<>();
        if (dependencies == null || !dependencies.has("dependencies")
                || !dependencies.get("dependencies").isJsonArray()) {
            return dependencyMap;
        }

        for (JsonElement dependencyElement : dependencies.getAsJsonArray("dependencies")) {
            if (!dependencyElement.isJsonObject()) {
                continue;
            }
            JsonObject dependency = dependencyElement.getAsJsonObject();
            String metadataId = getOptionalString(dependency, "pipelineMetadataId");
            String dependsOnId = getOptionalString(dependency, "dependentPipelineMetadataId");
            if (metadataId == null || dependsOnId == null) {
                continue;
            }

            JsonArray values = dependencyMap.computeIfAbsent(metadataId, ignored -> new JsonArray());
            values.add(dependsOnId);
        }

        return dependencyMap;
    }

    private JsonObject findExecutionForPipeline(
            JsonArray executions,
            String groupExecutionId,
            String instrumentUnitId,
            String groupExecutionStartTime) {
        if (executions == null || instrumentUnitId == null) {
            return null;
        }

        JsonObject fallback = null;
        for (JsonElement executionElement : executions) {
            if (!executionElement.isJsonObject()) {
                continue;
            }

            JsonObject execution = executionElement.getAsJsonObject();
            String executionInstrumentUnitId = getOptionalString(execution, "instrument_unit_id");
            if (!Objects.equals(instrumentUnitId, executionInstrumentUnitId)) {
                continue;
            }

            String parentId = getOptionalString(execution, "parent_id");
            if (Objects.equals(groupExecutionId, parentId)) {
                return execution;
            }

            if (fallback == null && isExecutionOnOrAfter(execution, groupExecutionStartTime)) {
                fallback = execution;
            }
        }

        return fallback;
    }

    private boolean isExecutionOnOrAfter(JsonObject execution, String threshold) {
        java.sql.Timestamp executionStart = parseTimestamp(
                getOptionalString(execution, "start_time"),
                getOptionalString(execution, "startTime"));
        java.sql.Timestamp thresholdTs = parseTimestamp(threshold);
        if (executionStart == null || thresholdTs == null) {
            return false;
        }
        return !executionStart.before(thresholdTs);
    }

    private String resolveExecutionStatus(JsonObject execution) {
        if (execution == null) {
            return "PENDING";
        }

        java.sql.Timestamp startTime = parseTimestamp(
                getOptionalString(execution, "start_time"),
                getOptionalString(execution, "startTime"));
        if (startTime == null) {
            return "WAITING";
        }

        java.sql.Timestamp endTime = parseTimestamp(
                getOptionalString(execution, "end_time"),
                getOptionalString(execution, "endTime"));
        if (endTime == null) {
            return "IN_PROGRESS";
        }

        String exception = getOptionalString(execution, "exception");
        if (exception == null || exception.isBlank()) {
            return "SUCCESSFUL";
        }
        if (exception.contains("Pipeline completed but errors were found")) {
            return "COMPLETED_WITH_ERRORS";
        }
        return "FAILED";
    }

    private int durationMillis(JsonObject execution) {
        if (execution == null) {
            return 0;
        }

        java.sql.Timestamp startTime = parseTimestamp(
                getOptionalString(execution, "start_time"),
                getOptionalString(execution, "startTime"));
        if (startTime == null) {
            return 0;
        }

        java.sql.Timestamp endTime = parseTimestamp(
                getOptionalString(execution, "end_time"),
                getOptionalString(execution, "endTime"));
        if (endTime == null) {
            return 0;
        }

        long millis = endTime.getTime() - startTime.getTime();
        if (millis <= 0L) {
            return 0;
        }
        return millis > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) millis;
    }

    private java.sql.Timestamp parseTimestamp(String... candidates) {
        if (candidates == null) {
            return null;
        }

        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            try {
                return java.sql.Timestamp.from(java.time.Instant.parse(candidate));
            } catch (Exception ignored) {
            }
            try {
                return java.sql.Timestamp.valueOf(candidate.replace('T', ' '));
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    // -- Pipeline group instrument unit executions ---------------------------------

    public String getPipelineGroupInstrumentUnitExecutions(ServiceCall serviceCall, Engine engine) throws Exception {
        String tapGroupUnitId = getTapGroupInstrumentUnitId(serviceCall.getParams());
        if (tapGroupUnitId != null) {
            JsonObject groupExecutionParams = instrumentUnitExecutionLookupParams(serviceCall.getParams(), tapGroupUnitId);
            JsonObject groupExecutionResult = perchExecute(serviceCall, "get_instrument_unit_executions", groupExecutionParams);
            String groupExecutions = unwrapDataArray(groupExecutionResult);
            if (!"[]".equals(groupExecutions)) {
                return groupExecutions;
            }
        }

        // DB function expects "group_name" but UI sends "name" - remap the key.
        JsonObject groupParams = serviceCall.getParams().deepCopy();
        if (groupParams.has("name") && !groupParams.has("group_name")) {
            groupParams.addProperty("group_name", groupParams.get("name").getAsString());
        }
        JsonObject groupResult = perchExecute(serviceCall, "get_group_by_name", groupParams);
        // If the group doesn't exist yet (no executions have run), return an empty array.
        if (groupResult == null || groupResult.keySet().isEmpty()) {
            return "[]";
        }
        String parentId;
        try {
            parentId = extractGroupId(groupResult);
        } catch (Exception e) {
            logger.debug("[getPipelineGroupInstrumentUnitExecutions] group not found, returning []: {}", e.getMessage());
            return "[]";
        }

        JsonObject execParams = instrumentUnitExecutionLookupParams(serviceCall.getParams(), parentId);
        JsonObject result = perchExecute(serviceCall, "get_instrument_unit_executions", execParams);

        return unwrapDataArray(result);
    }

    private JsonObject instrumentExecutionLookupParams(JsonObject sourceParams, String parentId) {
        JsonObject execParams = sourceParams == null ? new JsonObject() : sourceParams.deepCopy();
        execParams.remove("id");
        execParams.addProperty("parent_id", parentId);
        return execParams;
    }

    private JsonObject instrumentUnitExecutionLookupParams(JsonObject sourceParams, String instrumentUnitId) {
        JsonObject execParams = sourceParams == null ? new JsonObject() : sourceParams.deepCopy();
        execParams.remove("parent_id");
        execParams.addProperty("id", instrumentUnitId);
        return execParams;
    }

    private String getTapGroupInstrumentUnitId(JsonObject params) {
        String groupId = getOptionalString(params, "pipeline_group_id");
        if (groupId == null) groupId = getOptionalString(params, "groupId");
        if (groupId == null) return null;

        JsonObject tapParams = new JsonObject();
        tapParams.addProperty("id", groupId);
        JsonObject result = engineExecute(PIPELINE + "get_pipeline_metadata_group_instrument_unit_id", tapParams);
        JsonObject data = result.has("data") && result.get("data").isJsonObject()
                ? result.getAsJsonObject("data")
                : result;
        String instrumentUnitId = getOptionalString(data, "instrument_unit_id");
        return instrumentUnitId != null && !instrumentUnitId.isBlank() ? instrumentUnitId : null;
    }

    private String unwrapDataArray(JsonObject result) {
        if (result.has("data")) return result.get("data").toString();
        return result.toString();
    }

    private String getRequiredString(JsonObject object, String property) {
        String value = getOptionalString(object, property);
        if (value == null || value.isBlank()) {
            throw new ServiceCallHandlerException("Missing required property: " + property);
        }
        return value;
    }

    private String getOptionalString(JsonObject object, String property) {
        return object != null && object.has(property) && !object.get(property).isJsonNull()
                ? object.get(property).getAsString()
                : null;
    }

    // -- Default strategy ----------------------------------------------------------

    public JsonObject getDefaultStrategyForCustomerServer(int customerServerId, boolean read) {
        String strategyType = read ? "read" : "write";
        try (java.sql.Connection connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             java.sql.PreparedStatement preparedStatement = connection.prepareStatement("""
                     SELECT jsonb_build_object(
                         'id', ss.id,
                         'name', ss.name,
                         'path', ss.path,
                         'type', ss.type,
                         'is_default', ss.is_default,
                         'supported_server_id', ss.supported_server_id
                     )
                     FROM connector.customer_server cs
                     JOIN connector.server_strategies ss
                       ON ss.supported_server_id = cs.supported_server_id
                     WHERE cs.id = ?
                       AND ss.type = ?
                       AND ss.is_default = true
                     ORDER BY ss.id
                     LIMIT 1
                     """)) {
            preparedStatement.setInt(1, customerServerId);
            preparedStatement.setString(2, strategyType);
            try (java.sql.ResultSet resultSet = preparedStatement.executeQuery()) {
                if (resultSet.next() && resultSet.getString(1) != null) {
                    JsonElement parsed = JsonParser.parseString(resultSet.getString(1));
                    if (parsed.isJsonObject()) {
                        return parsed.getAsJsonObject();
                    }
                }
            }
        } catch (Exception e) {
            throw new ServiceCallHandlerException(e);
        }

        throw new ServiceCallHandlerException(
                "No default strategy found for customer server ID: " + customerServerId);
    }
}
