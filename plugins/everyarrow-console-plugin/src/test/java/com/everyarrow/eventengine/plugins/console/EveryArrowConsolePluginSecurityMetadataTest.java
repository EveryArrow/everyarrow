package com.everyarrow.eventengine.plugins.console;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.registry.ServiceRegistry;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.console.domain.ConsoleRequestScope;
import com.everyarrow.eventengine.plugins.console.domain.logs.PipelineLogPathPolicy;
import com.everyarrow.eventengine.plugins.console.processors.ConsoleDispatchHandler;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EveryArrowConsolePluginSecurityMetadataTest {

    @Test
    void aggregateDispatchRoutesAreAvailableBeforePluginHealthChecks() {
        TestEnginePluginContext context = new TestEnginePluginContext();
        EveryArrowConsolePlugin plugin = new EveryArrowConsolePlugin();

        try {
            plugin.onPreStart(context);

            assertAuthenticatedRoute(
                    context.registry.findRestRoute("POST", "/ea-console/event"),
                    "console_event_dispatch");
            assertAuthenticatedRoute(
                    context.registry.findRestRoute("POST", "/ea-console/query"),
                    "console_query_dispatch");
            assertAuthenticatedService(
                    context.registry.getDefinition("get_secured_objects"),
                    "get_secured_objects");
            assertAuthenticatedService(
                    context.registry.getDefinition("principal_effective_capability_select"),
                    "principal_effective_capability_select");
            assertAuthenticatedService(
                    context.registry.getDefinition("get_console_zone_item_access"),
                    "get_console_zone_item_access");
            assertAuthenticatedService(
                    context.registry.getDefinition("get_dittoe_resource_discovery"),
                    "get_dittoe_resource_discovery");
            assertAuthenticatedService(
                    context.registry.getDefinition("get_dittoe_resource_fields"),
                    "get_dittoe_resource_fields");
            assertAuthenticatedService(
                    context.registry.getDefinition("preview_dittoe_wizard_draft"),
                    "preview_dittoe_wizard_draft");
            ServiceCallDefinition copyDefinition = context.registry.getDefinition(
                    "EveryArrow.event_manager.project_connection_copy");
            assertNotNull(copyDefinition);
            assertEquals(ConsoleDispatchHandler.class.getName(), copyDefinition.getHandlerClass());
            assertEquals(1, context.realtimeGateway.listenerCount);
        } finally {
            plugin.onStop();
        }
    }

    @Test
    void childServiceCallsCopyParentSourceMetadataAndSecurityContext() {
        TestProcessor processor = new TestProcessor();
        ServiceCall parent = new ServiceCall(new Engine());
        parent.setType("console_event_dispatch");
        parent.setSource(ServiceCallSource.REST);
        parent.putMetadata("http.authorization", "Bearer parent-token");
        SecurityContext securityContext = new SecurityContext();
        securityContext.setAuthenticated(true);
        securityContext.setPrincipalId("principal-1");
        securityContext.addRole("console-user");
        parent.setSecurityContext(securityContext);

        ServiceCall child = processor.child(parent);

        assertEquals(ServiceCallSource.REST, child.getSource());
        assertEquals("Bearer parent-token", child.getMetadata("http.authorization"));
        assertNotNull(child.getSecurityContext());
        assertFalse(child.getSecurityContext() == parent.getSecurityContext());
        assertEquals("principal-1", child.getSecurityContext().getPrincipalId());
        assertEquals(true, child.getSecurityContext().getRoles().contains("console-user"));
    }

    @Test
    void authenticatedRequestScopeRejectsMismatchedCustomerId() {
        SecurityContext context = new SecurityContext();
        context.setAuthenticated(true);
        context.setCustomerId("customer-1");

        JsonObject inner = new JsonObject();
        inner.addProperty("customer_id", "customer-2");

        SecurityAccessDeniedException ex = assertThrows(
                SecurityAccessDeniedException.class,
                () -> ConsoleRequestScope.from(context).applyTo(inner));

        assertEquals("Request customer_id does not match authenticated customer scope", ex.getMessage());
    }

    @Test
    void authenticatedRequestScopePreservesAdministrativeTargetPrincipal() {
        SecurityContext context = new SecurityContext();
        context.setAuthenticated(true);
        context.setPrincipalId("authenticated-rashid");
        context.setCustomerId("customer-1");

        JsonObject inner = new JsonObject();
        inner.addProperty("principal_id", "selected-andrew");

        JsonObject scoped = ConsoleRequestScope.from(context).applyTo(inner);

        assertEquals("selected-andrew", scoped.get("principal_id").getAsString());
        assertEquals("authenticated-rashid", scoped.getAsJsonObject("_security").get("principal_id").getAsString());
        assertEquals("customer-1", scoped.get("customer_id").getAsString());
    }

    @Test
    void administrativeTargetScopeDoesNotSubstituteActorIdentity() {
        SecurityContext context = new SecurityContext();
        context.setAuthenticated(true);
        context.setPrincipalId("authenticated-admin");
        context.setAuthProviderId("admin-keycloak-subject");
        context.setEmail("admin@example.com");
        context.setCustomerId("customer-1");
        context.setConsoleId("console-1");

        JsonObject inner = new JsonObject();
        inner.addProperty("principal_id", "new-platform-user");
        inner.addProperty("email", "new-user@example.com");

        JsonObject scoped = ConsoleRequestScope.from(context).applyToAdministrativeTarget(inner);

        assertEquals("new-platform-user", scoped.get("principal_id").getAsString());
        assertEquals("new-user@example.com", scoped.get("email").getAsString());
        assertFalse(scoped.has("auth_provider_id"));
        assertEquals("customer-1", scoped.get("customer_id").getAsString());
        assertEquals("console-1", scoped.get("console_id").getAsString());

        JsonObject actor = scoped.getAsJsonObject("_security");
        assertEquals("authenticated-admin", actor.get("principal_id").getAsString());
        assertEquals("admin-keycloak-subject", actor.get("auth_provider_id").getAsString());
        assertEquals("admin@example.com", actor.get("email").getAsString());
    }

    @Test
    void trustedRequestScopeRejectsClientTenantOverride() {
        SecurityContext context = new SecurityContext();
        context.setAuthenticated(true);
        context.setPrincipalId("authenticated-rashid");
        context.setCustomerId("customer-1");

        JsonObject inner = new JsonObject();
        inner.addProperty("customer_id", "customer-2");

        SecurityAccessDeniedException ex = assertThrows(
                SecurityAccessDeniedException.class,
                () -> ConsoleRequestScope.from(context).applyTo(inner));

        assertEquals("Request customer_id does not match authenticated customer scope", ex.getMessage());
    }

    @Test
    void unauthenticatedRequestScopeRemovesClientTenantHint() {
        JsonObject inner = new JsonObject();
        inner.addProperty("customer_id", "customer-2");

        JsonObject scoped = ConsoleRequestScope.from((SecurityContext) null).applyTo(inner);

        assertFalse(scoped.has("customer_id"));
    }

    @Test
    void aggregateDispatchRejectsArbitraryDottedServiceType() {
        ConsoleDispatchHandler handler = new ConsoleDispatchHandler(new Engine());
        ServiceCall parent = new ServiceCall(new Engine());
        parent.setType("console_query_dispatch");
        parent.setSource(ServiceCallSource.REST);
        SecurityContext securityContext = new SecurityContext();
        securityContext.setAuthenticated(true);
        securityContext.setPrincipalId("principal-1");
        securityContext.setCustomerId("customer-1");
        parent.setSecurityContext(securityContext);

        JsonObject envelope = new JsonObject();
        envelope.addProperty("type", "security.access_control.api_key_delete");
        envelope.add("params", new JsonObject());
        parent.setParams(envelope);

        SecurityAccessDeniedException ex = assertThrows(
                SecurityAccessDeniedException.class,
                () -> handler.execute(parent));

        assertEquals(
                "Console dispatch type is not allowed: security.access_control.api_key_delete",
                ex.getMessage());
    }

    @Test
    void aggregateDispatchAllowsPipelineUpdatesAndBlocksDisabledModels() throws Exception {
        ConsoleDispatchHandler handler = new ConsoleDispatchHandler(new Engine());
        Method method = ConsoleDispatchHandler.class.getDeclaredMethod("isAllowedDispatchType", String.class);
        method.setAccessible(true);
        Method skipPerch = ConsoleDispatchHandler.class.getDeclaredMethod(
                "shouldSkipConsolePerchTracking", String.class);
        skipPerch.setAccessible(true);

        assertEquals(true, method.invoke(handler, "update_pipeline_metadata_dependencies"));
        assertEquals(true, method.invoke(handler, "get_console_navigation_items"));
        assertEquals(true, method.invoke(handler, "update_console_navigation_item"));
        assertEquals(false, method.invoke(handler, "create_console_zone_object"));
        assertEquals(false, method.invoke(handler, "complete_onboarding"));
        assertEquals(true, method.invoke(handler, "preview_dittoe_wizard_draft"));
        assertEquals(true, skipPerch.invoke(handler, "preview_dittoe_wizard_draft"));
        assertEquals(
                false,
                method.invoke(handler, "create_database_to_dittoe_foundry_demo"));
        assertEquals(false, method.invoke(handler, "get_models"));
        assertEquals(false, method.invoke(handler, "create_model"));
    }

    @Test
    void pipelineLogPathPolicyRejectsTraversalAndAbsoluteSegments() {
        Path root = Path.of("C:/ea-logs/customers/customer-1").toAbsolutePath().normalize();

        assertThrows(SecurityAccessDeniedException.class, () -> PipelineLogPathPolicy.resolveUnder(root, ".."));
        assertThrows(SecurityAccessDeniedException.class, () -> PipelineLogPathPolicy.resolveUnder(root, "C:\\Windows"));
        assertThrows(SecurityAccessDeniedException.class, () -> PipelineLogPathPolicy.resolveUnder(root, "pipeline%2fsecret"));
        assertThrows(SecurityAccessDeniedException.class, () -> PipelineLogPathPolicy.resolveUnder(root, "pipeline/secret"));
        assertFalse(PipelineLogPathPolicy.isSafeSegment("pipeline/secret"));
        assertTrue(PipelineLogPathPolicy.isSafeSegment("pipeline-metadata-id"));
    }

    @Test
    void pipelineLogPathPolicyRequiresResolvedPathUnderRoot() {
        Path root = Path.of("C:/ea-logs/customers/customer-1").toAbsolutePath().normalize();
        Path inside = PipelineLogPathPolicy.resolveUnder(root, "orchestrations", "group-1", "pipelines");

        assertEquals(root.resolve("orchestrations").resolve("group-1").resolve("pipelines"), inside);
        assertThrows(SecurityAccessDeniedException.class,
                () -> PipelineLogPathPolicy.requireContained(root, root.getParent().resolve("customer-2")));
    }

    private static void assertAuthenticatedRoute(ServiceCallDefinition definition, String serviceType) {
        assertNotNull(definition);
        assertEquals(serviceType, definition.getServiceType());
        assertNotNull(definition.getAnnotations().call);
        assertFalse(definition.getAnnotations().call.open);
        assertNotNull(definition.getAnnotations().secured);
        assertFalse(definition.getAnnotations().secured.isPublic);
    }

    private static void assertAuthenticatedService(ServiceCallDefinition definition, String serviceType) {
        assertAuthenticatedRoute(definition, serviceType);
        assertEquals(ConsoleDispatchHandler.class.getName(), definition.getHandlerClass());
    }

    private static final class TestEnginePluginContext implements EnginePluginContext {
        private final ServiceRegistry registry = new ServiceRegistry();
        private final Map<Class<?>, Object> services = new ConcurrentHashMap<>();
        private final NoOpRealtimeGateway realtimeGateway = new NoOpRealtimeGateway();

        private TestEnginePluginContext() {
            services.put(Engine.class, new Engine());
            services.put(ServiceRegistry.class, registry);
            services.put(RealtimeGateway.class, realtimeGateway);
        }

        @Override
        public String get(String key) {
            return null;
        }

        @Override
        public String get(String key, String defaultValue) {
            return defaultValue;
        }

        @Override
        public <T> T getService(Class<T> serviceType) {
            Object service = services.get(serviceType);
            return service == null ? null : serviceType.cast(service);
        }

        @Override
        public <T> void registerService(Class<T> type, T impl) {
            services.put(type, impl);
        }
    }

    private static final class NoOpRealtimeGateway implements RealtimeGateway {
        private int listenerCount;

        @Override
        public void addConnectionListener(Consumer<RealtimeConnection> listener) {
            listenerCount++;
        }

        @Override
        public void removeConnectionListener(Consumer<RealtimeConnection> listener) {
            listenerCount--;
        }

        @Override
        public void broadcast(String room, String event, Object... payload) {
        }

        @Override
        public Collection<RealtimeConnection> connectionsInRoom(String room) {
            return List.of();
        }
    }

    private static final class TestProcessor extends com.everyarrow.eventengine.plugins.console.processors.BaseProcessor {

        private TestProcessor() {
            super(new Engine());
        }

        private ServiceCall child(ServiceCall parent) {
            return newServiceCall(parent, new JsonObject(), "connector.get_customer_servers");
        }

        @Override
        public JsonElement execute(JsonObject params, String type, String source) {
            return new JsonObject();
        }
    }
}
