/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.everyarrow.utilities.security.HashUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityApiKeyServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-15T10:00:00Z");

    @Test
    void insertGeneratesKeyHashesItStoresPrefixAndReturnsRawKeyOnce() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.response.addProperty("id", "api-key-1");
        gateway.response.addProperty("key_prefix", "database-key-prefix");
        gateway.response.addProperty("key_hash", "stored-hash");
        SecurityCryptoService cryptoService = new SecurityCryptoService(() -> null);
        SecurityApiKeyService service = new SecurityApiKeyService(gateway, cryptoService);

        JsonObject params = new JsonObject();
        params.addProperty("principal_id", "principal-1");

        JsonObject result = service.insert(params);
        String generatedKey = result.get("key").getAsString();

        assertEquals(List.of("principal_credential_insert"), gateway.calls);
        assertNotNull(generatedKey);
        assertEquals("principal-1", gateway.capturedParams.get("principal_id").getAsString());
        assertEquals(HashUtils.sha256(generatedKey), gateway.capturedParams.get("key_hash").getAsString());
        assertEquals(generatedKey.substring(0, 16), gateway.capturedParams.get("key_prefix").getAsString());
        assertNotEquals(generatedKey, gateway.capturedParams.get("key_prefix").getAsString());
        assertEquals(gateway.capturedParams.get("key_prefix").getAsString(), result.get("key_prefix").getAsString());
        assertFalse(result.has("key_hash"));
    }

    @Test
    void insertRejectsClientSuppliedRawKeyOrHash() {
        CapturingGateway gateway = new CapturingGateway();
        SecurityApiKeyService service = new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("key", "raw-api-key");

        assertThrows(IllegalArgumentException.class, () -> service.insert(params));
        params.remove("key");
        params.addProperty("hash", "client-hash");
        assertThrows(IllegalArgumentException.class, () -> service.insert(params));
        params.remove("hash");
        params.add("key_hash", new JsonArray());
        assertThrows(IllegalArgumentException.class, () -> service.insert(params));
        params.remove("key_hash");
        params.addProperty("key_prefix", "client-prefix");
        assertThrows(IllegalArgumentException.class, () -> service.insert(params));
        assertTrue(gateway.calls.isEmpty());
    }

    @Test
    void insertAcceptsTemporaryExpiryUpToFiveHours() {
        CapturingGateway gateway = new CapturingGateway();
        SecurityApiKeyService service = serviceAt(gateway, NOW);
        JsonObject params = new JsonObject();
        params.addProperty("principal_id", "principal-1");
        params.addProperty("expires_in_hours", 5);

        JsonObject result = service.insert(params);

        assertEquals("2026-07-15T15:00:00Z", gateway.capturedParams.get("expires_at").getAsString());
        assertEquals("2026-07-15T15:00:00Z", result.get("expires_at").getAsString());
    }

    @Test
    void insertRejectsTemporaryExpiryBeyondFiveHours() {
        CapturingGateway gateway = new CapturingGateway();
        SecurityApiKeyService service = serviceAt(gateway, NOW);
        JsonObject params = new JsonObject();
        params.addProperty("principal_id", "principal-1");
        params.addProperty("expires_at", "2026-07-15T15:00:01Z");

        assertThrows(IllegalArgumentException.class, () -> service.insert(params));
        assertTrue(gateway.calls.isEmpty());
    }

    @Test
    void insertRejectsPastOrAmbiguousExpiry() {
        CapturingGateway gateway = new CapturingGateway();
        SecurityApiKeyService service = serviceAt(gateway, NOW);
        JsonObject params = new JsonObject();
        params.addProperty("principal_id", "principal-1");
        params.addProperty("expires_at", "2026-07-15T09:59:59Z");
        assertThrows(IllegalArgumentException.class, () -> service.insert(params));

        params.addProperty("expires_in_hours", 1);
        assertThrows(IllegalArgumentException.class, () -> service.insert(params));
        assertTrue(gateway.calls.isEmpty());
    }

    @Test
    void selectByKeyHashesAndStripsRawKeyBeforeDatabaseCallAndResponse() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.response.addProperty("key", "database-key-value");
        SecurityApiKeyService service = new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("key", "raw-api-key");

        JsonObject result = service.selectByKey(params);

        assertEquals(List.of("principal_credential_select_by_key_hash"), gateway.calls);
        assertEquals(HashUtils.sha256("raw-api-key"), gateway.capturedParams.get("key_hash").getAsString());
        assertFalse(gateway.capturedParams.has("key"));
        assertFalse(result.has("key"));
        assertFalse(result.has("key_hash"));
    }

    @Test
    void checkAccessHashesAndStripsApiKeyBeforeDatabaseCall() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.response.addProperty("status", "success");
        gateway.response.addProperty("principal_id", "principal-1");
        gateway.response.addProperty("customer_id", "customer-1");
        gateway.response.addProperty("key_hash", "stored-hash");
        SecurityApiKeyService service = new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("api_key", "raw-api-key");

        JsonObject result = service.checkAccess(params);

        assertEquals(List.of("check_api_key_access"), gateway.calls);
        assertEquals(HashUtils.sha256("raw-api-key"), gateway.capturedParams.get("key_hash").getAsString());
        assertFalse(gateway.capturedParams.has("api_key"));
        assertEquals("success", result.get("status").getAsString());
        assertEquals("principal-1", result.get("principal_id").getAsString());
        assertEquals("customer-1", result.get("customer_id").getAsString());
        assertFalse(result.has("key_hash"));
    }

    @Test
    void checkAccessAcceptsExistingKeyHashWithoutDoubleHashing() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.response.addProperty("status", "success");
        gateway.response.addProperty("principal_id", "principal-1");
        SecurityApiKeyService service = new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("key_hash", "already-hashed-key");

        JsonObject result = service.checkAccess(params);

        assertEquals(List.of("check_api_key_access"), gateway.calls);
        assertEquals("already-hashed-key", gateway.capturedParams.get("key_hash").getAsString());
        assertEquals("success", result.get("status").getAsString());
    }

    @Test
    void resolvePrincipalAcceptsHashAliasForLegacyCallers() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.response.addProperty("status", "success");
        gateway.response.addProperty("principal_id", "principal-1");
        SecurityApiKeyService service = new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("hash", "legacy-hash");

        JsonObject result = service.resolvePrincipal(params);

        assertEquals(List.of("resolve_principal"), gateway.calls);
        assertEquals("legacy-hash", gateway.capturedParams.get("key_hash").getAsString());
        assertFalse(gateway.capturedParams.has("hash"));
        assertEquals("principal-1", result.get("principal_id").getAsString());
    }

    @Test
    void resolvePrincipalPassesBearerIdentityWithoutRequiringApiKeyMaterial() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.response.addProperty("status", "success");
        gateway.response.addProperty("principal_id", "principal-1");
        SecurityApiKeyService service = new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("auth_provider_id", "keycloak-subject");
        params.addProperty("email", "admin@example.test");

        JsonObject result = service.resolvePrincipal(params);

        assertEquals(List.of("resolve_principal"), gateway.calls);
        assertEquals("keycloak-subject", gateway.capturedParams.get("auth_provider_id").getAsString());
        assertEquals("admin@example.test", gateway.capturedParams.get("email").getAsString());
        assertEquals("principal-1", result.get("principal_id").getAsString());
    }

    @Test
    void listByPrincipalStripsNestedReturnedKeyMaterial() {
        CapturingGateway gateway = new CapturingGateway();
        JsonObject nested = new JsonObject();
        nested.addProperty("id", "api-key-1");
        nested.addProperty("key_prefix", "database-key-value");
        nested.addProperty("key_hash", "stored-hash");
        gateway.response.add("api_key", nested);
        SecurityApiKeyService service = new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("principal_id", "principal-1");

        JsonObject result = service.listByPrincipal(params).getAsJsonObject();

        assertEquals(List.of("principal_credential_select_by_principal_id_and_is_active_row"), gateway.calls);
        assertEquals("principal-1", gateway.capturedParams.get("principal_id").getAsString());
        assertTrue(result.has("api_key"));
        assertFalse(result.getAsJsonObject("api_key").has("key"));
        assertFalse(result.getAsJsonObject("api_key").has("key_hash"));
        assertEquals("database-key-value", result.getAsJsonObject("api_key").get("key_prefix").getAsString());
    }

    @Test
    void listByPrincipalStripsKeyAndHashMaterialFromRows() {
        CapturingGateway gateway = new CapturingGateway();
        JsonArray rows = new JsonArray();
        JsonObject row = new JsonObject();
        row.addProperty("id", "api-key-1");
        row.addProperty("key_prefix", "database-key-prefix");
        row.addProperty("key_hash", "stored-hash");
        rows.add(row);
        gateway.responseArray = rows;
        SecurityApiKeyService service = new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("principal_id", "principal-1");

        JsonArray result = service.listByPrincipal(params).getAsJsonArray();

        assertEquals(List.of("principal_credential_select_by_principal_id_and_is_active_row"), gateway.calls);
        assertEquals("principal-1", gateway.capturedParams.get("principal_id").getAsString());
        JsonObject sanitized = result.get(0).getAsJsonObject();
        assertFalse(sanitized.has("key"));
        assertFalse(sanitized.has("key_hash"));
        assertEquals("database-key-prefix", sanitized.get("key_prefix").getAsString());
    }

    private SecurityApiKeyService serviceAt(CapturingGateway gateway, Instant instant) {
        return new SecurityApiKeyService(
                gateway,
                new SecurityCryptoService(() -> null),
                Clock.fixed(instant, ZoneOffset.UTC));
    }

    private static final class CapturingGateway extends SecurityDbGateway {
        private final List<String> calls = new ArrayList<>();
        private final JsonObject response = new JsonObject();
        private JsonArray responseArray;
        private JsonObject capturedParams;

        private CapturingGateway() {
            super(null);
        }

        @Override
        public JsonObject process(String functionName, JsonObject params) {
            calls.add(functionName);
            capturedParams = params == null ? new JsonObject() : params.deepCopy();
            return response.deepCopy();
        }

        @Override
        public com.google.gson.JsonElement processElement(String functionName, JsonObject params) {
            calls.add(functionName);
            capturedParams = params == null ? new JsonObject() : params.deepCopy();
            return responseArray == null ? response.deepCopy() : responseArray.deepCopy();
        }
    }
}
