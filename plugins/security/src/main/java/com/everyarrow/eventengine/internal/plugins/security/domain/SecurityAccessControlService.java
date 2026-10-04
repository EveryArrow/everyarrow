/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.google.gson.JsonObject;

public class SecurityAccessControlService {

    private final AccessControlDbGateway dbGateway;
    private final SecurityCryptoService cryptoService;

    public SecurityAccessControlService() {
        this(new AccessControlDbGateway(), new SecurityCryptoService());
    }

    public SecurityAccessControlService(AccessControlDbGateway dbGateway, SecurityCryptoService cryptoService) {
        this.dbGateway = dbGateway;
        this.cryptoService = cryptoService;
    }

    public JsonObject checkEveryArrowAdminAccess(JsonObject params) {
        JsonObject request = copy(params);
        String rawApiKey = optionalString(request, "api_key");
        if (rawApiKey != null) {
            request.addProperty("key_hash", cryptoService.hash(rawApiKey));
            request.remove("api_key");
        }

        return stripSensitiveInputs(dbGateway.process("check_everyarrow_admin_access", request));
    }

    public JsonObject authorizeServiceCall(JsonObject params) {
        JsonObject request = copy(params);
        JsonObject credential = credentialObject(request);
        hashAndRemoveRawKey(credential, "api_key");
        hashAndRemoveRawKey(credential, "key");
        return stripSensitiveInputs(dbGateway.process("authorize_service_call", request));
    }

    private JsonObject stripSensitiveInputs(JsonObject result) {
        if (result == null) {
            return new JsonObject();
        }
        result.remove("api_key");
        result.remove("key");
        result.remove("hash");
        result.remove("key_hash");
        return result;
    }

    private JsonObject credentialObject(JsonObject request) {
        if (request == null) {
            return new JsonObject();
        }
        if (request.has("credential") && request.get("credential").isJsonObject()) {
            return request.getAsJsonObject("credential");
        }

        JsonObject credential = new JsonObject();
        request.add("credential", credential);
        return credential;
    }

    private void hashAndRemoveRawKey(JsonObject credential, String key) {
        String rawApiKey = optionalString(credential, key);
        if (rawApiKey == null) {
            return;
        }

        credential.addProperty("key_hash", cryptoService.hash(rawApiKey));
        credential.remove(key);
    }

    private JsonObject copy(JsonObject params) {
        return params == null ? new JsonObject() : params.deepCopy();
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
