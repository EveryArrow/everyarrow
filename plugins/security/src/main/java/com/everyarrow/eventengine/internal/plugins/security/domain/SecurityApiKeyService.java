/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

public class SecurityApiKeyService {

    static final Duration MAX_TEMPORARY_KEY_LIFETIME = Duration.ofHours(5);

    private final SecurityDbGateway dbGateway;
    private final SecurityCryptoService cryptoService;
    private final Clock clock;

    public SecurityApiKeyService() {
        this(new SecurityDbGateway(), new SecurityCryptoService(), Clock.systemUTC());
    }

    public SecurityApiKeyService(SecurityDbGateway dbGateway, SecurityCryptoService cryptoService) {
        this(dbGateway, cryptoService, Clock.systemUTC());
    }

    SecurityApiKeyService(SecurityDbGateway dbGateway, SecurityCryptoService cryptoService, Clock clock) {
        this.dbGateway = dbGateway;
        this.cryptoService = cryptoService;
        this.clock = clock;
    }

    public JsonObject insert(JsonObject params) {
        JsonObject request = copy(params);
        rejectClientSuppliedKeyMaterial(request);

        String principalId = firstNonBlank(optionalString(request, "principal_id"), optionalString(request, "user_id"));
        if (principalId == null) {
            throw new IllegalArgumentException("principal_id is required");
        }

        String rawKey = cryptoService.generateApiKey();
        String prefix = cryptoService.prefix(rawKey);
        Instant now = clock.instant();
        Instant expiresAt = temporaryExpiry(request, now);

        JsonObject insert = new JsonObject();
        insert.addProperty("id", UUID.randomUUID().toString());
        insert.addProperty("principal_id", principalId);
        insert.addProperty("credential_type", "api_key");
        insert.addProperty("credential_provider", "app_security.principal_credential");
        insert.addProperty("credential_subject", prefix);
        insert.addProperty("name", firstNonBlank(optionalString(request, "name"), "Generated API Key"));
        insert.addProperty("key_prefix", prefix);
        insert.addProperty("key_hash", cryptoService.hash(rawKey));
        if (hasNonNull(request, "customer_id")) {
            insert.add("customer_id", request.get("customer_id"));
        }
        if (hasNonNull(request, "created_by_id")) {
            insert.add("created_by_id", request.get("created_by_id"));
        }
        if (hasNonNull(request, "last_updated_by_id")) {
            insert.add("last_updated_by_id", request.get("last_updated_by_id"));
        }
        if (hasNonNull(request, "source_reference")) {
            insert.add("source_reference", request.get("source_reference"));
        }
        if (expiresAt != null) {
            insert.addProperty("expires_at", expiresAt.toString());
        }
        insert.addProperty("created_at", now.toString());
        insert.addProperty("updated_at", now.toString());
        insert.addProperty("is_active_row", true);

        JsonObject createResult = dbGateway.process("principal_credential_insert", insert);
        throwIfError(createResult, "principal_credential_insert");

        JsonObject result = new JsonObject();
        result.addProperty("status", "success");
        result.addProperty("message", "Rows inserted successfully");
        result.addProperty("id", insert.get("id").getAsString());
        result.addProperty("principal_id", principalId);
        if (insert.has("customer_id")) {
            result.add("customer_id", insert.get("customer_id"));
        }
        result.addProperty("name", insert.get("name").getAsString());
        result.addProperty("credential_type", "api_key");
        result.addProperty("key", rawKey);
        result.addProperty("key_prefix", prefix);
        if (expiresAt != null) {
            result.addProperty("expires_at", expiresAt.toString());
        }
        return result;
    }

    public JsonElement listByPrincipal(JsonObject params) {
        return getAllForUser(params);
    }

    public JsonElement getAllForUser(JsonObject params) {
        JsonObject request = copy(params);
        String principalId = firstNonBlank(optionalString(request, "principal_id"), optionalString(request, "user_id"));
        if (principalId != null) {
            JsonObject lookup = new JsonObject();
            lookup.addProperty("principal_id", principalId);
            lookup.addProperty("is_active_row", true);
            return stripStoredKeyMaterial(
                    dbGateway.processElement("principal_credential_select_by_principal_id_and_is_active_row", lookup));
        }

        String customerId = optionalString(request, "customer_id");
        if (customerId != null) {
            JsonObject lookup = new JsonObject();
            lookup.addProperty("customer_id", customerId);
            return stripStoredKeyMaterial(dbGateway.processElement("principal_credential_select_by_customer_id", lookup));
        }

        return new JsonArray();
    }

    public JsonObject selectByKey(JsonObject params) {
        JsonObject request = copy(params);
        String rawKey = optionalString(request, "key");
        if (rawKey != null) {
            request.addProperty("key_hash", cryptoService.hash(rawKey));
            request.remove("key");
        }
        normalizeHashAlias(request);

        return firstObject(stripStoredKeyMaterial(dbGateway.processElement("principal_credential_select_by_key_hash", request)));
    }

    public JsonObject delete(JsonObject params) {
        JsonObject request = copy(params);
        String id = optionalString(request, "id");
        if (id == null) {
            throw new IllegalArgumentException("id is required");
        }

        JsonObject existing = dbGateway.process("principal_credential_select_one", objectWith("id", id));
        throwIfError(existing, "principal_credential_select_one");
        if (existing == null || existing.entrySet().isEmpty()) {
            return new JsonObject();
        }

        existing.addProperty("is_active_row", false);
        existing.addProperty("updated_at", clock.instant().toString());
        JsonObject result = dbGateway.process("principal_credential_update", existing);
        throwIfError(result, "principal_credential_update");
        return stripStoredKeyMaterial(result);
    }

    public JsonObject selectByUserId(JsonObject params) {
        return firstObject(getAllForUser(params));
    }

    public JsonObject checkAccess(JsonObject params) {
        return processApiKeyFunction("check_api_key_access", params);
    }

    public JsonObject resolveCustomerScope(JsonObject params) {
        return processApiKeyFunction("resolve_customer_scope", params);
    }

    public JsonObject resolvePrincipal(JsonObject params) {
        JsonObject request = copy(params);
        if (hasNonNull(request, "auth_provider_id") || hasNonNull(request, "email")) {
            JsonObject result = dbGateway.process("resolve_principal", request);
            throwIfError(result, "resolve_principal");
            return stripStoredKeyMaterial(result);
        }
        return processApiKeyFunction("resolve_principal", params);
    }

    public JsonObject getCustomerId(JsonObject params) {
        JsonObject credential = activeCredentialByApiKey(params);
        JsonObject result = new JsonObject();
        if (credential.has("customer_id") && !credential.get("customer_id").isJsonNull()) {
            result.add("value", credential.get("customer_id"));
            result.add("customer_id", credential.get("customer_id"));
        }
        return result;
    }

    public JsonObject getUserId(JsonObject params) {
        JsonObject credential = activeCredentialByApiKey(params);
        JsonObject result = new JsonObject();
        if (credential.has("principal_id") && !credential.get("principal_id").isJsonNull()) {
            result.add("value", credential.get("principal_id"));
            result.add("user_id", credential.get("principal_id"));
            result.add("principal_id", credential.get("principal_id"));
        }
        return result;
    }

    private JsonObject processApiKeyFunction(String functionName, JsonObject params) {
        JsonObject request = copy(params);
        normalizeApiKeyMaterial(request);
        JsonObject result = dbGateway.process(functionName, request);
        throwIfError(result, functionName);
        return stripStoredKeyMaterial(result);
    }

    private JsonObject activeCredentialByApiKey(JsonObject params) {
        JsonObject request = copy(params);
        normalizeApiKeyMaterial(request);
        JsonObject credential = firstObject(
                stripStoredKeyMaterial(dbGateway.processElement("principal_credential_select_by_key_hash", request)));
        if (credential == null || credential.entrySet().isEmpty() || !isActive(credential) || isExpired(credential)) {
            throw new IllegalArgumentException("API key was not found, is inactive, or has expired");
        }
        return credential;
    }

    private Instant temporaryExpiry(JsonObject request, Instant now) {
        String explicitExpiry = optionalString(request, "expires_at");
        String hoursValue = optionalString(request, "expires_in_hours");
        if (explicitExpiry != null && hoursValue != null) {
            throw new IllegalArgumentException("Use either expires_at or expires_in_hours, not both");
        }

        Instant expiresAt = explicitExpiry == null ? expiryFromHours(hoursValue, now) : parseExpiry(explicitExpiry);
        if (expiresAt == null) {
            return null;
        }
        if (!expiresAt.isAfter(now)) {
            throw new IllegalArgumentException("API key expiry must be in the future");
        }
        if (expiresAt.isAfter(now.plus(MAX_TEMPORARY_KEY_LIFETIME))) {
            throw new IllegalArgumentException("Temporary API keys may not live longer than 5 hours");
        }
        return expiresAt;
    }

    private Instant expiryFromHours(String value, Instant now) {
        if (value == null) {
            return null;
        }
        try {
            long hours = Long.parseLong(value);
            if (hours < 1 || hours > MAX_TEMPORARY_KEY_LIFETIME.toHours()) {
                throw new IllegalArgumentException("expires_in_hours must be between 1 and 5");
            }
            return now.plus(Duration.ofHours(hours));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("expires_in_hours must be a whole number between 1 and 5", ex);
        }
    }

    private Instant parseExpiry(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("expires_at must be an ISO-8601 timestamp", ex);
        }
    }

    private boolean isExpired(JsonObject credential) {
        String expiresAt = optionalString(credential, "expires_at");
        return expiresAt != null && !parseExpiry(expiresAt).isAfter(clock.instant());
    }

    private void normalizeApiKeyMaterial(JsonObject request) {
        if (request == null) {
            throw new IllegalArgumentException("api_key or key_hash is required");
        }

        String apiKey = firstNonBlank(optionalString(request, "api_key"), optionalString(request, "key"));
        if (apiKey != null) {
            request.addProperty("key_hash", cryptoService.hash(apiKey));
            request.remove("api_key");
            request.remove("key");
            request.remove("hash");
            return;
        }

        normalizeHashAlias(request);
        if (optionalString(request, "key_hash") == null) {
            throw new IllegalArgumentException("api_key or key_hash is required");
        }
    }

    private void normalizeHashAlias(JsonObject request) {
        if (request == null || request.has("key_hash")) {
            return;
        }

        String hash = optionalString(request, "hash");
        if (hash != null) {
            request.addProperty("key_hash", hash);
            request.remove("hash");
        }
    }

    private void rejectClientSuppliedKeyMaterial(JsonObject request) {
        if (hasNonNull(request, "key")
                || hasNonNull(request, "hash")
                || hasNonNull(request, "key_hash")
                || hasNonNull(request, "key_prefix")) {
            throw new IllegalArgumentException("API keys are generated by Security; omit key and hash material from create requests");
        }
    }

    private JsonObject stripStoredKeyMaterial(JsonObject result) {
        if (result == null) {
            return new JsonObject();
        }
        stripStoredKeyMaterial((JsonElement) result);
        return result;
    }

    private JsonElement stripStoredKeyMaterial(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return element;
        }
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) {
                stripStoredKeyMaterial(child);
            }
            return array;
        }
        if (!element.isJsonObject()) {
            return element;
        }

        JsonObject object = element.getAsJsonObject();
        if (object.has("key") && !object.has("key_prefix")) {
            object.add("key_prefix", object.get("key"));
        }
        object.remove("key");
        object.remove("hash");
        object.remove("key_hash");

        for (String key : object.keySet().toArray(String[]::new)) {
            stripStoredKeyMaterial(object.get(key));
        }
        return object;
    }

    private JsonObject copy(JsonObject params) {
        return params == null ? new JsonObject() : params.deepCopy();
    }

    private JsonObject objectWith(String key, String value) {
        JsonObject object = new JsonObject();
        object.addProperty(key, value);
        return object;
    }

    private boolean hasNonNull(JsonObject object, String key) {
        return object != null && object.has(key) && !object.get(key).isJsonNull();
    }

    private boolean isActive(JsonObject object) {
        return object != null
                && (!object.has("is_active_row")
                || object.get("is_active_row").isJsonNull()
                || object.get("is_active_row").getAsBoolean());
    }

    private JsonObject firstObject(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return new JsonObject();
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            throwIfError(object, "security_api_key_lookup");
            return object;
        }
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) {
                if (child != null && child.isJsonObject()) {
                    return child.getAsJsonObject();
                }
            }
        }
        return new JsonObject();
    }

    private void throwIfError(JsonObject result, String functionName) {
        if (result == null) {
            return;
        }
        String status = optionalString(result, "status");
        if (status != null && status.equalsIgnoreCase("error")) {
            throw new IllegalStateException(functionName + " failed: " + optionalString(result, "message"));
        }
        String error = optionalString(result, "error");
        if (error != null) {
            throw new IllegalStateException(functionName + " failed: " + error);
        }
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String optionalString(JsonObject object, String key) {
        if (object == null || key == null || !object.has(key) || object.get(key).isJsonNull()) {
            return null;
        }
        try {
            String value = object.get(key).getAsString();
            return value == null || value.isBlank() ? null : value;
        } catch (Exception ignored) {
            return null;
        }
    }
}
