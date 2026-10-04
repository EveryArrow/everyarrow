package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.utilities.aws.KmsCryptoHelper;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.security.CryptoUtils;
import com.google.gson.JsonObject;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.everyarrow.utilities.json.JsonUtils.existsAndNotNull;

/**
 * Server encryption/decryption helper.
 * Protected-field metadata uses the registry; saved endpoint comparison is customer-scoped JDBC.
 */
public class ServerHelper {
    private static final List<String> REQUIRED_PROTECTED_FIELDS = List.of("host", "username", "user", "password");

    /**
     * Returns the encryption key, trying SECRET_KEY first and falling back to
     * MASTER_SECRET_KEY. Production environments may only define MASTER_SECRET_KEY.
     */
    private static String getEncryptionKey() {
        String key = Environment.getInstance().get("SECRET_KEY");
        if (key == null || key.isBlank()) {
            key = Environment.getInstance().get("MASTER_SECRET_KEY");
        }
        return key;
    }

    public static void encryptCustomerServer(ServiceCall serviceCall) {
        JsonObject params = serviceCall.getParams();
        JsonObject connectionProperties = params.get("connection_properties").getAsJsonObject();

        int supportedServerId = params.get("supported_server_id").getAsInt();
        if (!serviceCall.getType().endsWith("update_customer_server") || !existsAndNotNull(params, "id")) {
            encryptConnectionProperties(supportedServerId, connectionProperties);
            return;
        }
        try (var connection = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection()) {
            encryptUpdatedConnectionProperties(connection, params.get("customer_id").getAsString(),
                    params.get("id").getAsInt(), supportedServerId, connectionProperties);
        } catch (java.sql.SQLException failure) {
            throw new IllegalStateException("Could not prepare saved connection update.", failure);
        }
    }

    /** Preserve unchanged endpoint ciphertext so credential rotation does not invalidate verified identity. */
    static void encryptUpdatedConnectionProperties(java.sql.Connection connection, String customer, int id,
            int supportedServerId, JsonObject properties) throws java.sql.SQLException {
        JsonObject stored;
        try (var query = connection.prepareStatement("""
                SELECT connection_properties::text FROM connector.customer_server
                WHERE id=? AND customer_id=?::uuid
                """)) {
            query.setInt(1, id);
            query.setString(2, customer);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new java.sql.SQLException("Owned saved connection not found.");
                stored = com.google.gson.JsonParser.parseString(rows.getString(1)).getAsJsonObject();
            }
        }
        JsonObject unchangedEndpoint = new JsonObject();
        for (String field : List.of("host", "port", "database")) {
            if (existsAndNotNull(stored, field) && existsAndNotNull(properties, field)
                    && decryptConnectionValue(stored.get(field).getAsString()).equals(properties.get(field).getAsString())) {
                unchangedEndpoint.add(field, stored.get(field));
            }
        }
        encryptConnectionProperties(supportedServerId, properties);
        unchangedEndpoint.entrySet().forEach(entry -> properties.add(entry.getKey(), entry.getValue()));
    }

    public static void encryptConnectionProperties(int supportedServerId, JsonObject connectionProperties) {
        Set<String> protectedProperties = getProtectedConnectionFields(supportedServerId);

        for (String protectedProperty : protectedProperties) {
            if (existsAndNotNull(connectionProperties, protectedProperty)) {
                connectionProperties.addProperty(protectedProperty,
                        encryptConnectionValue(connectionProperties.get(protectedProperty).getAsString()));
            }
        }
    }

    public static void decryptCustomerServer(JsonObject customerServer) {
        Set<String> protectedProperties = getProtectedConnectionFields(customerServer.get("supported_server_id").getAsInt());

        JsonObject connectionProperties = customerServer.get("connection_details").getAsJsonObject();

        for (String protectedProperty : protectedProperties) {
            if (existsAndNotNull(connectionProperties, protectedProperty)) {
                connectionProperties.addProperty(protectedProperty,
                        decryptConnectionValue(connectionProperties.get(protectedProperty).getAsString()));
            }
        }
    }

    public static void decryptConnectionDetails(JsonObject connectionDetails) {
        if (connectionDetails == null) {
            return;
        }

        for (String key : connectionDetails.keySet()) {
            if (connectionDetails.get(key).isJsonPrimitive()
                    && connectionDetails.get(key).getAsJsonPrimitive().isString()) {
                connectionDetails.addProperty(key,
                        decryptConnectionValue(connectionDetails.get(key).getAsString()));
            }
        }
    }

    private static Set<String> getProtectedConnectionFields(int supportedServerId) {
        Set<String> protectedFields = new LinkedHashSet<>(PostgresHelper.getProtectedFields(supportedServerId));
        protectedFields.addAll(REQUIRED_PROTECTED_FIELDS);
        return protectedFields;
    }

    private static String decryptConnectionValue(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        if (isKmsEncrypted(value)) {
            return KmsCryptoHelper.decrypt(value);
        }

        String encryptionKey = getEncryptionKey();
        if (encryptionKey == null || encryptionKey.isBlank()) {
            return value;
        }

        try {
            return CryptoUtils.decrypt(value, CryptoUtils.createKeyFromString(encryptionKey));
        } catch (Exception ignored) {
            return value;
        }
    }

    private static String encryptConnectionValue(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        return CryptoUtils.encrypt(value, CryptoUtils.createKeyFromString(getEncryptionKey()));
    }

    private static boolean isKmsEncrypted(String value) {
        return value.startsWith("ENC[") && value.endsWith("]");
    }
}
