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
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityUserRoleServiceTest {

    private static final String PRINCIPAL_ID = "11111111-1111-1111-1111-111111111111";
    private static final String CUSTOMER_ID = "22222222-2222-2222-2222-222222222222";
    private static final String ROLE_ID = "55555555-5555-5555-5555-555555555555";
    private static final String ASSIGNMENT_ID = "66666666-6666-6666-6666-666666666666";
    private static final String PROJECT_ID = "77777777-7777-7777-7777-777777777777";

    @Test
    void assignRoleUsesPrincipalRoleAssignmentInsertPayload() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.enqueueProcess("principal_role_assignment_insert", success());
        SecurityUserRoleService service = new SecurityUserRoleService(gateway);

        JsonElement result = service.assignRole(callWithPrincipalAndRole());

        assertEquals(List.of("principal_role_assignment_insert"), gateway.calls);
        JsonObject insert = gateway.lastProcessPayload("principal_role_assignment_insert");
        assertEquals(PRINCIPAL_ID, insert.get("principal_id").getAsString());
        assertEquals(ROLE_ID, insert.get("role_id").getAsString());
        assertEquals(CUSTOMER_ID, insert.get("customer_id").getAsString());
        assertFalse(insert.has("console_user_id"));
        assertTrue(result.getAsJsonObject().get("assigned").getAsBoolean());
    }

    @Test
    void deleteRoleAssignmentUsesPrincipalRoleAssignmentDeletePayload() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.enqueueProcess("principal_role_assignment_delete", success());
        SecurityUserRoleService service = new SecurityUserRoleService(gateway);

        JsonElement result = service.deleteRoleAssignment(callWithAssignmentId());

        assertEquals(List.of("principal_role_assignment_delete"), gateway.calls);
        assertEquals(ASSIGNMENT_ID, gateway.lastProcessPayload("principal_role_assignment_delete").get("id").getAsString());
        assertFalse(result.getAsJsonObject().get("assigned").getAsBoolean());
    }

    @Test
    void listRoleAssignmentsByPrincipalUsesPrincipalSelector() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.enqueueElement("principal_role_assignment_select_by_principal", array(assignment(true)));
        SecurityUserRoleService service = new SecurityUserRoleService(gateway);

        ServiceCall call = new ServiceCall();
        JsonObject params = new JsonObject();
        params.addProperty("principal_id", PRINCIPAL_ID);
        call.setParams(params);

        JsonArray result = service.listRoleAssignmentsByPrincipal(call).getAsJsonArray();

        assertEquals(1, result.size());
        assertEquals(ROLE_ID, result.get(0).getAsJsonObject().get("role_id").getAsString());
        assertEquals(List.of("principal_role_assignment_select_by_principal"), gateway.calls);
    }

    @Test
    void listProjectAssignmentsUsesAuthenticatedCustomerScope() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.enqueueElement("project_role_assignment_list", array(assignment(true)));
        SecurityUserRoleService service = new SecurityUserRoleService(gateway);

        JsonArray result = service.listProjectRoleAssignments(projectCall()).getAsJsonArray();

        assertEquals(1, result.size());
        assertEquals(List.of("project_role_assignment_list"), gateway.calls);
        JsonObject payload = gateway.lastElementPayload("project_role_assignment_list");
        assertEquals(PROJECT_ID, payload.get("project_id").getAsString());
        assertEquals(CUSTOMER_ID, payload.get("customer_id").getAsString());
    }

    @Test
    void assignProjectRoleUsesDedicatedValidatedFunction() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.enqueueProcess("project_role_assignment_create", success());
        SecurityUserRoleService service = new SecurityUserRoleService(gateway);
        ServiceCall call = projectCall();
        call.getParams().addProperty("target_principal_id", PRINCIPAL_ID);
        call.getParams().addProperty("role_id", ROLE_ID);

        JsonObject result = service.assignProjectRole(call).getAsJsonObject();

        assertEquals(List.of("project_role_assignment_create"), gateway.calls);
        JsonObject payload = gateway.lastProcessPayload("project_role_assignment_create");
        assertEquals(PRINCIPAL_ID, payload.get("principal_id").getAsString());
        assertEquals(PROJECT_ID, payload.get("project_id").getAsString());
        assertEquals(CUSTOMER_ID, payload.get("customer_id").getAsString());
        assertTrue(result.get("assigned").getAsBoolean());
    }

    @Test
    void revokeProjectRoleUsesDedicatedSoftRevokeFunction() {
        CapturingGateway gateway = new CapturingGateway();
        gateway.enqueueProcess("project_role_assignment_revoke", success());
        SecurityUserRoleService service = new SecurityUserRoleService(gateway);
        ServiceCall call = projectCall();
        call.getParams().addProperty("assignment_id", ASSIGNMENT_ID);

        JsonObject result = service.revokeProjectRoleAssignment(call).getAsJsonObject();

        assertEquals(List.of("project_role_assignment_revoke"), gateway.calls);
        JsonObject payload = gateway.lastProcessPayload("project_role_assignment_revoke");
        assertEquals(ASSIGNMENT_ID, payload.get("assignment_id").getAsString());
        assertEquals(CUSTOMER_ID, payload.get("customer_id").getAsString());
        assertFalse(result.get("assigned").getAsBoolean());
    }

    @Test
    void projectProjectionUsesAuthenticatedCustomerScope() {
        CapturingGateway gateway = new CapturingGateway();
        JsonObject projection = success();
        projection.add("principals", new JsonArray());
        gateway.enqueueProcess("project_security_projection", projection);
        SecurityUserRoleService service = new SecurityUserRoleService(gateway);

        JsonObject result = service.getProjectSecurityProjection(projectCall()).getAsJsonObject();

        assertTrue(result.has("principals"));
        JsonObject payload = gateway.lastProcessPayload("project_security_projection");
        assertEquals(PROJECT_ID, payload.get("project_id").getAsString());
        assertEquals(CUSTOMER_ID, payload.get("customer_id").getAsString());
    }

    @Test
    void projectServicesRejectCustomerScopeOverrides() {
        CapturingGateway gateway = new CapturingGateway();
        SecurityUserRoleService service = new SecurityUserRoleService(gateway);
        ServiceCall call = projectCall();
        call.getParams().addProperty("customer_id", "99999999-9999-4999-8999-999999999999");

        assertThrows(IllegalArgumentException.class, () -> service.listProjectRoleAssignments(call));
        assertTrue(gateway.calls.isEmpty());
    }

    private ServiceCall callWithPrincipalAndRole() {
        ServiceCall call = new ServiceCall();
        JsonObject params = new JsonObject();
        params.addProperty("principal_id", PRINCIPAL_ID);
        params.addProperty("role_id", ROLE_ID);
        call.setParams(params);

        SecurityContext context = new SecurityContext();
        context.setCustomerId(CUSTOMER_ID);
        call.setSecurityContext(context);
        return call;
    }

    private ServiceCall callWithAssignmentId() {
        ServiceCall call = new ServiceCall();
        JsonObject params = new JsonObject();
        params.addProperty("id", ASSIGNMENT_ID);
        call.setParams(params);
        return call;
    }

    private ServiceCall projectCall() {
        ServiceCall call = new ServiceCall();
        JsonObject params = new JsonObject();
        params.addProperty("project_id", PROJECT_ID);
        call.setParams(params);

        SecurityContext context = new SecurityContext();
        context.setCustomerId(CUSTOMER_ID);
        call.setSecurityContext(context);
        return call;
    }

    private JsonObject assignment(boolean active) {
        JsonObject assignment = new JsonObject();
        assignment.addProperty("id", ASSIGNMENT_ID);
        assignment.addProperty("principal_id", PRINCIPAL_ID);
        assignment.addProperty("role_id", ROLE_ID);
        assignment.addProperty("is_active_row", active);
        return assignment;
    }

    private JsonObject success() {
        JsonObject success = new JsonObject();
        success.addProperty("status", "success");
        return success;
    }

    private JsonArray array(JsonObject row) {
        JsonArray array = new JsonArray();
        array.add(row);
        return array;
    }

    private static final class CapturingGateway extends SecurityDbGateway {
        private final List<String> calls = new ArrayList<>();
        private final Map<String, Queue<JsonElement>> elementResponses = new HashMap<>();
        private final Map<String, Queue<JsonObject>> processResponses = new HashMap<>();
        private final Map<String, JsonObject> lastProcessPayloadByFunction = new HashMap<>();
        private final Map<String, JsonObject> lastElementPayloadByFunction = new HashMap<>();

        private CapturingGateway() {
            super(null);
        }

        private void enqueueElement(String functionName, JsonElement response) {
            elementResponses.computeIfAbsent(functionName, ignored -> new ArrayDeque<>()).add(response);
        }

        private void enqueueProcess(String functionName, JsonObject response) {
            processResponses.computeIfAbsent(functionName, ignored -> new ArrayDeque<>()).add(response);
        }

        private JsonObject lastProcessPayload(String functionName) {
            return lastProcessPayloadByFunction.get(functionName);
        }

        private JsonObject lastElementPayload(String functionName) {
            return lastElementPayloadByFunction.get(functionName);
        }

        @Override
        public JsonObject process(String functionName, JsonObject params) {
            calls.add(functionName);
            lastProcessPayloadByFunction.put(functionName, params == null ? new JsonObject() : params.deepCopy());
            Queue<JsonObject> queue = processResponses.get(functionName);
            if (queue == null || queue.isEmpty()) {
                return new JsonObject();
            }
            return queue.remove().deepCopy();
        }

        @Override
        public JsonElement processElement(String functionName, JsonObject params) {
            calls.add(functionName);
            lastElementPayloadByFunction.put(functionName, params == null ? new JsonObject() : params.deepCopy());
            Queue<JsonElement> queue = elementResponses.get(functionName);
            if (queue == null || queue.isEmpty()) {
                return new JsonArray();
            }
            return queue.remove().deepCopy();
        }
    }
}
