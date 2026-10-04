package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.utilities.aws.KmsCryptoHelper;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.security.CryptoUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.everyarrow.utilities.json.JsonUtils.existsAndNotNull;

public class ServerHelper {

    private static final FoundryPostgresHelper POSTGRES_HELPER = new FoundryPostgresHelper();
    private static final List<String> REQUIRED_PROTECTED_FIELDS = List.of("host", "username", "user", "password");
    private static final Set<String> VISIBLE_CONNECTION_FIELDS = Set.of("host", "username", "user");

    private static String getSecretKey() {
        String secretKey = Environment.getInstance().get("SECRET_KEY");
        if (secretKey == null || secretKey.isBlank()) {
            secretKey = Environment.getInstance().get("MASTER_SECRET_KEY");
        }
        return secretKey;
    }

    private static String getConnectionKmsKeyId() {
        for (String key : List.of("FOUNDRY_CONNECTION_KMS_KEY_ID", "FOUNDRY_KMS_KEY_ID", "EA_KMS_KEY_ID", "KMS_KEY_ID")) {
            String value = Environment.getInstance().get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    public static List<String> getProtectedFields(int supportedServerId) {
        String queryStatement = "SELECT property_key FROM connector.supported_server_properties WHERE supported_server_id = ? AND is_protected = true;";
        List<String> protectedFields = new ArrayList<>();

        try (Connection connection = POSTGRES_HELPER.getFoundryConnection();
             PreparedStatement preparedStatement = connection.prepareStatement(queryStatement)) {
            preparedStatement.setInt(1, supportedServerId);
            ResultSet resultSet = preparedStatement.executeQuery();
            while (resultSet.next()) {
                protectedFields.add(resultSet.getString(1));
            }
        } catch (SQLException e) {
            throw new ServiceCallHandlerException(e);
        }
        return protectedFields;
    }

    public static void encryptCustomerServer(ServiceCall serviceCall) {
        JsonObject params = serviceCall.getParams();
        Set<String> protectedProperties = getServerConnectionProtectedFields(params.get("supported_server_id").getAsInt());
        JsonObject connectionProperties = params.get("connection_properties").getAsJsonObject();

        for (String protectedProperty : protectedProperties) {
            if (existsAndNotNull(connectionProperties, protectedProperty)) {
                connectionProperties.addProperty(protectedProperty,
                        encryptConnectionValue(connectionProperties.get(protectedProperty).getAsString()));
            }
        }
    }

    public static void preserveExistingProtectedConnectionFields(JsonObject params, JsonObject existingConnectionProperties) {
        if (params == null
                || existingConnectionProperties == null
                || !params.has("supported_server_id")
                || !params.has("connection_properties")
                || !params.get("connection_properties").isJsonObject()) {
            return;
        }

        Set<String> protectedProperties = getServerConnectionProtectedFields(params.get("supported_server_id").getAsInt());
        JsonObject incomingConnectionProperties = params.getAsJsonObject("connection_properties");
        for (String protectedProperty : protectedProperties) {
            if (!hasText(incomingConnectionProperties, protectedProperty)
                    && existsAndNotNull(existingConnectionProperties, protectedProperty)) {
                incomingConnectionProperties.add(protectedProperty, existingConnectionProperties.get(protectedProperty).deepCopy());
            }
        }
    }

    public static void redactCustomerServer(JsonObject customerServer) {
        if (customerServer == null || !customerServer.has("supported_server_id")) {
            return;
        }

        Set<String> encryptedProperties = getServerConnectionProtectedFields(customerServer.get("supported_server_id").getAsInt());
        Set<String> protectedProperties = fieldsToRedact(encryptedProperties);
        JsonArray protectedFields = new JsonArray();
        for (String protectedProperty : protectedProperties) {
            protectedFields.add(protectedProperty);
        }
        customerServer.add("protected_connection_fields", protectedFields);

        if (customerServer.has("connection_details") && customerServer.get("connection_details").isJsonObject()) {
            prepareConnectionDetailsForDisplay(
                    customerServer.getAsJsonObject("connection_details"), encryptedProperties, protectedProperties);
        }
        if (customerServer.has("connection_properties") && customerServer.get("connection_properties").isJsonObject()) {
            prepareConnectionDetailsForDisplay(
                    customerServer.getAsJsonObject("connection_properties"), encryptedProperties, protectedProperties);
        }
    }

    public static void decryptCustomerServer(JsonObject customerServer) {
        Set<String> protectedProperties = getServerConnectionProtectedFields(customerServer.get("supported_server_id").getAsInt());
        JsonObject connectionProperties = customerServer.get("connection_details").getAsJsonObject();

        for (String protectedProperty : protectedProperties) {
            if (existsAndNotNull(connectionProperties, protectedProperty)) {
                connectionProperties.addProperty(protectedProperty, decryptConnectionValue(connectionProperties.get(protectedProperty).getAsString()));
            }
        }
    }

    public static void decryptConnectionDetails(JsonObject connectionDetails) {
        for (String key : connectionDetails.keySet()) {
            if (connectionDetails.get(key).isJsonPrimitive()
                    && connectionDetails.get(key).getAsJsonPrimitive().isString()) {
                connectionDetails.addProperty(key, decryptConnectionValue(connectionDetails.get(key).getAsString()));
            }
        }
    }

    public static void encryptRequiredConnectionFields(JsonObject connectionDetails) {
        if (connectionDetails == null) {
            return;
        }

        for (String protectedProperty : REQUIRED_PROTECTED_FIELDS) {
            if (existsAndNotNull(connectionDetails, protectedProperty)) {
                connectionDetails.addProperty(protectedProperty,
                        encryptConnectionValue(connectionDetails.get(protectedProperty).getAsString()));
            }
        }
    }

    private static void redactConnectionDetails(JsonObject connectionDetails, Set<String> protectedProperties) {
        for (String protectedProperty : protectedProperties) {
            connectionDetails.remove(protectedProperty);
        }
    }

    static Set<String> fieldsToRedact(Set<String> encryptedProperties) {
        Set<String> fields = new LinkedHashSet<>(encryptedProperties);
        fields.removeAll(VISIBLE_CONNECTION_FIELDS);
        return fields;
    }

    private static void prepareConnectionDetailsForDisplay(
            JsonObject connectionDetails,
            Set<String> encryptedProperties,
            Set<String> protectedProperties) {
        for (String visibleField : VISIBLE_CONNECTION_FIELDS) {
            if (encryptedProperties.contains(visibleField) && existsAndNotNull(connectionDetails, visibleField)) {
                connectionDetails.addProperty(
                        visibleField,
                        decryptConnectionValue(connectionDetails.get(visibleField).getAsString()));
            }
        }
        redactConnectionDetails(connectionDetails, protectedProperties);
    }

    private static Set<String> getServerConnectionProtectedFields(int supportedServerId) {
        Set<String> protectedFields = new LinkedHashSet<>(getProtectedFields(supportedServerId));
        protectedFields.addAll(REQUIRED_PROTECTED_FIELDS);
        return protectedFields;
    }

    private static boolean hasText(JsonObject object, String property) {
        return object != null
                && object.has(property)
                && !object.get(property).isJsonNull()
                && object.get(property).isJsonPrimitive()
                && !object.get(property).getAsString().isBlank();
    }

    private static String decryptConnectionValue(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        if (isKmsEncrypted(value)) {
            return KmsCryptoHelper.decrypt(value);
        }

        String secretKey = getSecretKey();
        if (secretKey == null || secretKey.isBlank()) {
            return value;
        }

        try {
            return CryptoUtils.decrypt(value, CryptoUtils.createKeyFromString(secretKey));
        } catch (Exception ignored) {
            return value;
        }
    }

    private static String encryptConnectionValue(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        if (isKmsEncrypted(value)) {
            return value;
        }

        String kmsKeyId = getConnectionKmsKeyId();
        if (kmsKeyId != null && !kmsKeyId.isBlank()) {
            return KmsCryptoHelper.encrypt(kmsKeyId, value);
        }

        String secretKey = getSecretKey();
        if (secretKey == null || secretKey.isBlank()) {
            throw new ServiceCallHandlerException("Missing encryption configuration for Foundry server connections. Set FOUNDRY_CONNECTION_KMS_KEY_ID or SECRET_KEY.");
        }
        return CryptoUtils.encrypt(value, CryptoUtils.createKeyFromString(secretKey));
    }

    private static boolean isKmsEncrypted(String value) {
        return value.startsWith("ENC[") && value.endsWith("]");
    }
}
