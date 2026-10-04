/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public class CreateCustomerService {

    private final SecurityDbGateway dbGateway;

    public CreateCustomerService() {
        this(new SecurityDbGateway());
    }

    public CreateCustomerService(SecurityDbGateway dbGateway) {
        this.dbGateway = dbGateway;
    }

    public JsonElement createCustomer(ServiceCall call) {
        JsonObject params = call == null ? null : call.getParams();
        JsonObject request = params == null ? new JsonObject() : params.deepCopy();
        request.addProperty("signup_principal_id", authenticatedPrincipalId(call));

        JsonObject result = dbGateway.process("customer_create", request);
        throwIfError(result, "customer_create");
        return result;
    }

    private String authenticatedPrincipalId(ServiceCall call) {
        SecurityContext context = call == null ? null : call.getSecurityContext();
        String principalId = context == null ? null : context.getPrincipalId();
        if (principalId == null || principalId.isBlank()) {
            throw new IllegalStateException("customer_create requires an authenticated principal");
        }
        return principalId.trim();
    }

    private void throwIfError(JsonObject result, String functionName) {
        if (result == null) {
            return;
        }

        String status = optionalString(result, "status");
        if (status != null && status.equalsIgnoreCase("error")) {
            throw new IllegalStateException(errorMessage(result, functionName));
        }

        String error = optionalString(result, "error");
        if (error != null) {
            throw new IllegalStateException(errorMessage(result, functionName));
        }
    }

    private String errorMessage(JsonObject result, String functionName) {
        String detail = optionalString(result, "message");
        if (detail == null) {
            detail = optionalString(result, "error");
        }
        return detail == null ? functionName + " failed" : functionName + " failed: " + detail;
    }

    private String optionalString(JsonObject obj, String key) {
        if (obj == null || key == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        try {
            String value = obj.get(key).getAsString();
            return value == null || value.isBlank() ? null : value;
        } catch (Exception ignored) {
            return null;
        }
    }
}
