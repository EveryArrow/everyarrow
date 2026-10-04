package com.everyarrow.eventengine.plugins.console.processors;

import com.everyarrow.eventengine.plugins.console.domain.ConsoleServiceContracts;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlatformProjectDispatchContractTest {
    @Test
    void delegationUsesCanonicalProjectRoutesAndRejectsUntracedOwners() {
        var engine = new com.everyarrow.eventengine.boot.Engine();
        var handler = new ConsoleDispatchHandler(engine);
        var call = new com.everyarrow.eventengine.core.services.runtime.ServiceCall(engine);
        var params = new com.google.gson.JsonObject();
        call.setParams(params);
        params.addProperty("type", "get_console");
        assertEquals("get_console", handler.impersonationOperation(call));
        params.addProperty("type", "create_project");
        assertEquals(ConsoleServiceContracts.PROJECT_CREATE, handler.impersonationOperation(call));
        params.addProperty("type", "get_projects");
        assertEquals(ConsoleServiceContracts.PROJECT_SELECT_BY_CUSTOMER_ID, handler.impersonationOperation(call));
        params.addProperty("type", "claim_runner_attempt");
        org.junit.jupiter.api.Assertions.assertNull(handler.impersonationOperation(call));
    }

    @Test
    void routesLazyPerchOperationsHierarchyToCanonicalService() throws Exception {
        Field routesField = ConsoleDispatchHandler.class.getDeclaredField("ROUTES");
        routesField.setAccessible(true);

        @SuppressWarnings("unchecked")
        Map<String, String> routes = (Map<String, String>) routesField.get(null);

        assertEquals("swarm.runner.claim", routes.get("claim_runner_attempt"));

        assertEquals(
                "perch:get_operations_hierarchy",
                routes.get("get_operations_hierarchy"));
    }

    @Test
    void routesProjectOperationsToCanonicalDatabaseServices() throws Exception {
        Field routesField = ConsoleDispatchHandler.class.getDeclaredField("ROUTES");
        routesField.setAccessible(true);

        @SuppressWarnings("unchecked")
        Map<String, String> routes = (Map<String, String>) routesField.get(null);

        assertEquals(ConsoleServiceContracts.PROJECT_SELECT_BY_CUSTOMER_ID, routes.get("get_projects"));
        assertEquals(ConsoleServiceContracts.PROJECT_SELECT_ONE, routes.get("get_project"));
        assertEquals(ConsoleServiceContracts.PROJECT_CREATE, routes.get("create_project"));
        assertEquals(ConsoleServiceContracts.PROJECT_UPDATE, routes.get("update_project"));
        assertEquals(ConsoleServiceContracts.PROJECT_ARCHIVE, routes.get("archive_project"));
        assertEquals(
                ConsoleServiceContracts.PROJECT_RESOLVE_DEFAULT,
                routes.get("resolve_default_project"));
        assertEquals(
                ConsoleServiceContracts.PROJECT_CONNECTION_SELECT_BY_PROJECT_ID,
                routes.get("get_project_connections"));
        assertEquals(
                ConsoleServiceContracts.PROJECT_CONNECTION_ASSOCIATE,
                routes.get("associate_project_connection"));
        assertEquals(
                ConsoleServiceContracts.PROJECT_CONNECTION_DISSOCIATE,
                routes.get("dissociate_project_connection"));
        assertEquals(
                ConsoleServiceContracts.PROJECT_CONNECTION_COPY,
                routes.get("copy_project_connection"));
    }

    @Test
    void routesDittoeProjectMutationsToProjectScopedDatabaseServices() throws Exception {
        Field routesField = ConsoleDispatchHandler.class.getDeclaredField("ROUTES");
        routesField.setAccessible(true);

        @SuppressWarnings("unchecked")
        Map<String, String> routes = (Map<String, String>) routesField.get(null);

        assertEquals(
                ConsoleServiceContracts.PIPELINE + ".pipeline_metadata_group_update",
                routes.get("update_pipeline_metadata_group"));
        assertEquals(
                ConsoleServiceContracts.PIPELINE + ".pipeline_metadata_group_mapping_insert",
                routes.get("add_pipeline_metadata_mapping"));
        assertEquals(
                ConsoleServiceContracts.PIPELINE + ".pipeline_metadata_group_mapping_delete",
                routes.get("delete_pipeline_metadata_mapping"));
    }

    @Test
    void routesProjectAccessToCanonicalSecurityServices() throws Exception {
        Field routesField = ConsoleDispatchHandler.class.getDeclaredField("ROUTES");
        routesField.setAccessible(true);

        @SuppressWarnings("unchecked")
        Map<String, String> routes = (Map<String, String>) routesField.get(null);

        assertEquals(
                ConsoleServiceContracts.PROJECT_ROLE_ASSIGNMENT_LIST,
                routes.get("get_project_role_assignments"));
        assertEquals(
                ConsoleServiceContracts.PROJECT_ROLE_ASSIGNMENT_CREATE,
                routes.get("create_project_role_assignment"));
        assertEquals(
                ConsoleServiceContracts.PROJECT_ROLE_ASSIGNMENT_REVOKE,
                routes.get("revoke_project_role_assignment"));
        assertEquals(
                ConsoleServiceContracts.PROJECT_SECURITY_PROJECTION,
                routes.get("get_project_security"));
    }
}
