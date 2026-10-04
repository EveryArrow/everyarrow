package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Applies the protected-value boundary for project connection copies.
 * Database ownership, connection creation, and customer validation remain
 * atomic in {@code event_manager.project_connection_copy}.
 */
public final class ProjectConnectionService {
    private static final String DATABASE = "EveryArrow";
    private static final String SCHEMA = "event_manager";
    private static final String COPY_FUNCTION = "project_connection_copy";

    private final com.everyarrow.eventengine.core.services.runtime.PostgresHelper postgresHelper =
            new com.everyarrow.eventengine.core.services.runtime.PostgresHelper();

    public JsonElement copy(ServiceCall serviceCall) throws SQLException {
        JsonObject params = serviceCall.getParams().deepCopy();
        String customerId = requiredString(params, "customer_id");
        String projectId = requiredString(params, "project_id");
        int sourceConnectionId = requiredInteger(params, "source_customer_server_id");
        JsonObject replacements = requiredObject(params, "replacement_properties");

        int supportedServerId = findSupportedServerId(customerId, projectId, sourceConnectionId);
        ServerHelper.encryptConnectionProperties(supportedServerId, replacements);
        params.addProperty("protected_values_encrypted", true);

        JsonElement result = postgresHelper.processDbFunctionElement(
                DATABASE,
                SCHEMA,
                COPY_FUNCTION,
                "json",
                params);
        if (result != null && result.isJsonObject()) {
            JsonObject object = result.getAsJsonObject();
            if (object.has("status") && "error".equalsIgnoreCase(object.get("status").getAsString())) {
                String message = object.has("message")
                        ? object.get("message").getAsString()
                        : "Project connection copy failed";
                throw new ServiceCallHandlerException(message);
            }
        }
        return result;
    }

    private int findSupportedServerId(String customerId, String projectId, int sourceConnectionId)
            throws SQLException {
        try (Connection connection = ConnectionPool.getPostgresConnection(DATABASE);
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT cs.supported_server_id
                     FROM connector.customer_server cs
                     JOIN event_manager.project p
                       ON p.id = ?::uuid
                      AND p.customer_id = cs.customer_id
                     WHERE cs.id = ?
                       AND cs.customer_id = ?::uuid
                       AND p.status = 'ACTIVE'
                     """)) {
            statement.setString(1, projectId);
            statement.setInt(2, sourceConnectionId);
            statement.setString(3, customerId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next() || resultSet.getObject(1) == null) {
                    throw new ServiceCallHandlerException(
                            "Active project or customer-scoped source connection not found");
                }
                return resultSet.getInt(1);
            }
        }
    }

    private static String requiredString(JsonObject params, String name) {
        if (!params.has(name) || params.get(name).isJsonNull()) {
            throw new IllegalArgumentException("Missing required parameter: " + name);
        }
        String value = params.get(name).getAsString();
        if (value.isBlank()) {
            throw new IllegalArgumentException("Missing required parameter: " + name);
        }
        return value;
    }

    private static int requiredInteger(JsonObject params, String name) {
        if (!params.has(name) || params.get(name).isJsonNull()) {
            throw new IllegalArgumentException("Missing required parameter: " + name);
        }
        return params.get(name).getAsInt();
    }

    private static JsonObject requiredObject(JsonObject params, String name) {
        if (!params.has(name) || !params.get(name).isJsonObject()) {
            throw new IllegalArgumentException(name + " must be a JSON object");
        }
        return params.getAsJsonObject(name);
    }
}
