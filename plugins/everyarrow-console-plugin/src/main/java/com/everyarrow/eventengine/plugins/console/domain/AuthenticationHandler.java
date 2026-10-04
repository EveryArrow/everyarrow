package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.console.EveryArrowConsolePlugin;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves the engine-verified realtime identity to local principal and
 * customer records. Token verification remains exclusively in Event Manager.
 */
public final class AuthenticationHandler {

    private static final Logger logger = LoggerFactory.getLogger(AuthenticationHandler.class);
    private static final String INTERNAL_SECURITY_CALL_METADATA = "security.internalCall";
    private static final ConcurrentHashMap<String, SocketAuthData> AUTH_DATA =
            new ConcurrentHashMap<>();

    public boolean resolveIdentity(RealtimeConnection connection) {
        try {
            String authProviderId = connection.getAuthProviderId();
            if (authProviderId == null || authProviderId.isBlank()) {
                throw new IllegalArgumentException("Verified auth provider identity is missing");
            }

            JsonObject authParams = new JsonObject();
            authParams.addProperty("auth_provider_id", authProviderId);
            if (connection.getEmail() != null && !connection.getEmail().isBlank()) {
                authParams.addProperty("email", connection.getEmail());
            }

            Engine engine = EveryArrowConsolePlugin.getEngine();
            JsonObject principalResult =
                    engineExecute(engine, ConsoleServiceContracts.RESOLVE_PRINCIPAL, authParams.deepCopy());
            String principalId = extractId(principalResult, "principal_id");
            String customerId = extractOptionalId(principalResult, "customer_id");
            if (customerId == null || customerId.isBlank()) {
                JsonObject customerResult =
                        engineExecute(engine, ConsoleServiceContracts.RESOLVE_CUSTOMER_SCOPE, authParams.deepCopy());
                customerId = extractId(customerResult, "customer_id");
            }

            AUTH_DATA.put(connection.getId(), new SocketAuthData(
                    authProviderId, principalId, customerId));
            logger.info(
                    "Realtime identity resolved for connection {}: customerId={}, principalId={}",
                    connection.getId(),
                    customerId,
                    principalId);
            return true;
        } catch (Exception error) {
            logger.error(
                    "Could not resolve realtime identity for connection {}",
                    connection.getId(),
                    error);
            return false;
        }
    }

    public SocketAuthData getAuthData(RealtimeConnection connection) {
        SocketAuthData data = connection == null ? null : AUTH_DATA.get(connection.getId());
        if (data == null) {
            throw new IllegalStateException("No authenticated data found for realtime connection");
        }
        return data;
    }

    public void removeAuthData(RealtimeConnection connection) {
        if (connection != null) {
            AUTH_DATA.remove(connection.getId());
        }
    }

    public static SocketAuthData getAuthData(String connectionId) {
        return connectionId == null ? null : AUTH_DATA.get(connectionId);
    }

    private JsonObject engineExecute(Engine engine, String serviceType, JsonObject params) throws Exception {
        ServiceCall call = new ServiceCall();
        call.setType(serviceType);
        call.setParams(params == null ? new JsonObject() : params);
        call.putMetadata(INTERNAL_SECURITY_CALL_METADATA, true);
        ServiceCallResponse response = engine.execute(call);
        return response.getBodyAsObject() == null ? new JsonObject() : response.getBodyAsObject();
    }

    private String extractId(JsonObject result, String preferredKey) {
        String value = extractOptionalId(result, preferredKey);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "Could not extract " + preferredKey + " from response: " + result);
        }
        return value;
    }

    private String extractOptionalId(JsonObject result, String preferredKey) {
        if (hasValue(result, preferredKey)) {
            return result.get(preferredKey).getAsString();
        }
        if (hasValue(result, "id")) {
            return result.get("id").getAsString();
        }
        if (hasValue(result, "value")) {
            return result.get("value").getAsString();
        }
        if (result.has("data") && result.get("data").isJsonObject()) {
            JsonObject data = result.getAsJsonObject("data");
            if (hasValue(data, preferredKey)) {
                return data.get(preferredKey).getAsString();
            }
            if (hasValue(data, "id")) {
                return data.get("id").getAsString();
            }
        }
        if (result.has("data") && result.get("data").isJsonPrimitive()) {
            return result.get("data").getAsString();
        }
        return null;
    }

    private boolean hasValue(JsonObject object, String key) {
        return object != null
                && object.has(key)
                && !object.get(key).isJsonNull()
                && object.get(key).isJsonPrimitive();
    }

    public record SocketAuthData(
            String authProviderId,
            String principalId,
            String customerId) {

        public String getAuthProviderId() {
            return authProviderId;
        }

        public String getPrincipalId() {
            return principalId;
        }

        public String getCustomerId() {
            return customerId;
        }

        public JsonObject toPerchParams() {
            JsonObject json = new JsonObject();
            if (authProviderId != null) {
                json.addProperty("auth_provider_id", authProviderId);
            }
            if (principalId != null) {
                json.addProperty("principal_id", principalId);
            }
            if (customerId != null) {
                json.addProperty("customer_id", customerId);
            }
            return json;
        }
    }
}
