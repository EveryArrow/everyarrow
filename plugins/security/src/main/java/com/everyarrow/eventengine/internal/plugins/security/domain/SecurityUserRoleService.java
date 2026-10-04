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

public class SecurityUserRoleService {

    private final SecurityDbGateway dbGateway;

    public SecurityUserRoleService() {
        this(new SecurityDbGateway());
    }

    public SecurityUserRoleService(SecurityDbGateway dbGateway) {
        this.dbGateway = dbGateway;
    }

    public JsonElement listCustomerPrincipals(ServiceCall call) {
        JsonObject params = params(call);
        addResolvedCustomerId(call, params);
        return dbGateway.processElement("principal_select_by_customer_id", params);
    }

    public JsonElement listRoleAssignmentsByPrincipal(ServiceCall call) {
        JsonObject params = params(call);
        addTargetPrincipalId(params);
        return dbGateway.processElement("principal_role_assignment_select_by_principal", params);
    }

    public JsonElement listProjectRoleAssignments(ServiceCall call) {
        JsonObject params = params(call);
        addAuthenticatedCustomerId(call, params);
        JsonElement result = dbGateway.processElement("project_role_assignment_list", params);
        throwIfError(result, "project_role_assignment_list");
        return result;
    }

    public JsonElement getProjectSecurityProjection(ServiceCall call) {
        JsonObject params = params(call);
        addAuthenticatedCustomerId(call, params);
        JsonObject result = dbGateway.process("project_security_projection", params);
        throwIfError(result, "project_security_projection");
        return result;
    }

    public JsonElement assignRole(ServiceCall call) {
        JsonObject params = params(call);
        addTargetPrincipalId(params);
        addResolvedCustomerId(call, params);
        JsonObject result = dbGateway.process("principal_role_assignment_insert", params);
        throwIfError(result, "principal_role_assignment_insert");
        result.addProperty("assigned", true);
        return result;
    }

    public JsonElement assignProjectRole(ServiceCall call) {
        JsonObject params = params(call);
        addTargetPrincipalId(params);
        addAuthenticatedCustomerId(call, params);
        JsonObject result = dbGateway.process("project_role_assignment_create", params);
        throwIfError(result, "project_role_assignment_create");
        result.addProperty("assigned", true);
        return result;
    }

    public JsonElement deleteRoleAssignment(ServiceCall call) {
        JsonObject params = params(call);
        JsonObject result = dbGateway.process("principal_role_assignment_delete", params);
        throwIfError(result, "principal_role_assignment_delete");
        result.addProperty("assigned", false);
        return result;
    }

    public JsonElement revokeProjectRoleAssignment(ServiceCall call) {
        JsonObject params = params(call);
        addAuthenticatedCustomerId(call, params);
        JsonObject result = dbGateway.process("project_role_assignment_revoke", params);
        throwIfError(result, "project_role_assignment_revoke");
        result.addProperty("assigned", false);
        return result;
    }

    private void addTargetPrincipalId(JsonObject params) {
        String principalId = firstNonBlank(
                optionalString(params, "principal_id"),
                optionalString(params, "target_principal_id"));
        if (principalId != null) {
            params.addProperty("principal_id", principalId);
        }
    }

    private void addResolvedCustomerId(ServiceCall call, JsonObject params) {
        if (optionalString(params, "customer_id") != null) {
            return;
        }

        SecurityContext context = call == null ? null : call.getSecurityContext();
        if (context != null && context.getCustomerId() != null && !context.getCustomerId().isBlank()) {
            params.addProperty("customer_id", context.getCustomerId());
            return;
        }

        JsonObject result = dbGateway.process("resolve_customer_scope", params);
        String customerId = optionalString(result, "customer_id");
        if (customerId != null) {
            params.addProperty("customer_id", customerId);
        }
    }

    private void addAuthenticatedCustomerId(ServiceCall call, JsonObject params) {
        SecurityContext context = call == null ? null : call.getSecurityContext();
        String authenticatedCustomerId = context == null ? null : firstNonBlank(context.getCustomerId());
        String requestedCustomerId = optionalString(params, "customer_id");
        if (authenticatedCustomerId != null) {
            if (requestedCustomerId != null && !authenticatedCustomerId.equals(requestedCustomerId)) {
                throw new IllegalArgumentException("customer_id does not match authenticated customer scope");
            }
            params.addProperty("customer_id", authenticatedCustomerId);
            return;
        }
        addResolvedCustomerId(call, params);
    }

    private JsonObject params(ServiceCall call) {
        JsonObject params = call == null ? null : call.getParams();
        return params == null ? new JsonObject() : params.deepCopy();
    }

    private void throwIfError(JsonElement result, String functionName) {
        if (result == null || !result.isJsonObject()) {
            return;
        }
        JsonObject resultObject = result.getAsJsonObject();
        String status = optionalString(resultObject, "status");
        if ("error".equalsIgnoreCase(status)) {
            throw new IllegalStateException(functionName + " failed");
        }
        if (optionalString(resultObject, "error") != null) {
            throw new IllegalStateException(functionName + " failed");
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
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
