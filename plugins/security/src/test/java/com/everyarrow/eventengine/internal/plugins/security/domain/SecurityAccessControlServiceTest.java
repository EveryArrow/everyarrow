/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.everyarrow.utilities.security.HashUtils;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SecurityAccessControlServiceTest {

    @Test
    void checkEveryArrowAdminAccessHashesAndStripsApiKeyBeforeDatabaseCall() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.response.addProperty("authenticated", true);
        gateway.response.addProperty("value", true);
        gateway.response.addProperty("key_hash", "stored-hash");
        SecurityAccessControlService service = new SecurityAccessControlService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject params = new JsonObject();
        params.addProperty("api_key", "raw-api-key");

        JsonObject result = service.checkEveryArrowAdminAccess(params);

        assertEquals(List.of("check_everyarrow_admin_access"), gateway.calls);
        assertEquals(HashUtils.sha256("raw-api-key"), gateway.capturedParams.get("key_hash").getAsString());
        assertFalse(gateway.capturedParams.has("api_key"));
        assertFalse(result.has("key_hash"));
        assertFalse(result.has("api_key"));
    }

    @Test
    void authorizeServiceCallHashesNestedApiKeyBeforeDatabaseCall() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.response.addProperty("authenticated", true);
        gateway.response.addProperty("authorized", true);
        gateway.response.addProperty("key_hash", "stored-hash");
        SecurityAccessControlService service = new SecurityAccessControlService(
                gateway,
                new SecurityCryptoService(() -> null));

        JsonObject credential = new JsonObject();
        credential.addProperty("credential_kind", "api_key");
        credential.addProperty("api_key", "raw-api-key");
        JsonObject params = new JsonObject();
        params.add("credential", credential);

        JsonObject result = service.authorizeServiceCall(params);

        assertEquals(List.of("authorize_service_call"), gateway.calls);
        JsonObject capturedCredential = gateway.capturedParams.getAsJsonObject("credential");
        assertEquals(HashUtils.sha256("raw-api-key"), capturedCredential.get("key_hash").getAsString());
        assertFalse(capturedCredential.has("api_key"));
        assertFalse(result.has("key_hash"));
        assertFalse(result.has("api_key"));
    }

    private static final class CapturingGateway extends AccessControlDbGateway {
        private final List<String> calls = new ArrayList<>();
        private final JsonObject response = new JsonObject();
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
    }
}
