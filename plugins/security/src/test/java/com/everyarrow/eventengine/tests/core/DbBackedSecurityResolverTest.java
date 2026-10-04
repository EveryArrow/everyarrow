/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.tests.core;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.internal.plugins.security.DbBackedSecurityAuthorizationResolver;
import com.everyarrow.eventengine.internal.plugins.security.DbBackedSecurityPrincipalResolver;
import com.everyarrow.eventengine.core.hooks.SecurityAuthorizationResolver;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.hooks.SecurityPrincipalResolver;
import com.everyarrow.eventengine.core.security.SecurityDecisionCache;
import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.plugins.LoadedPlugin;
import com.everyarrow.eventengine.core.services.plugins.PluginClassLoader;
import com.everyarrow.eventengine.core.services.plugins.PluginDescriptor;
import com.everyarrow.eventengine.core.services.plugins.PluginManager;
import com.everyarrow.eventengine.core.services.plugins.PluginServiceRegistrySource;
import com.everyarrow.eventengine.core.services.registry.ServiceRegistry;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.cache.BoundedTtlCache;
import com.everyarrow.utilities.cache.CachePolicy;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DbBackedSecurityResolverTest {

    @Test
    void principalResolverCallsSecurityRegistryFunctionsThroughServiceCallExecute() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot());
        DbBackedSecurityPrincipalResolver resolver = new DbBackedSecurityPrincipalResolver(engine);

        SecurityPrincipalResolver.ResolvedPrincipal principal = resolver.resolveByApiKey("raw-api-key");

        assertEquals("principal-1", principal.principalId());
        assertEquals("customer-1", principal.customerId());
        assertEquals(List.of(SecurityServiceContract.RESOLVE_PRINCIPAL), engine.serviceTypes);
        assertTrue(engine.internalSecurityMarkers.stream().allMatch(Boolean::booleanValue));
    }

    @Test
    void principalResolverDoesNotCacheExpiringApiKeys() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot());
        DbBackedSecurityPrincipalResolver resolver =
                new DbBackedSecurityPrincipalResolver(engine, securityDecisionCache());

        resolver.resolveByApiKey("raw-api-key");
        resolver.resolveByApiKey("raw-api-key");

        assertEquals(List.of(
                SecurityServiceContract.RESOLVE_PRINCIPAL,
                SecurityServiceContract.RESOLVE_PRINCIPAL), engine.serviceTypes);
    }

    @Test
    void authorizationResolverSendsSecuredItemAndServiceTypeInOneAuthorizationCall() throws Exception {
        CapturingEngine engine = new CapturingEngine(
                createSecurityPluginRoot(),
                List.of("perch.telemetry.start_group"));
        DbBackedSecurityAuthorizationResolver resolver = new DbBackedSecurityAuthorizationResolver(engine);

        boolean authorized = resolver.isAuthorized(new SecurityAuthorizationResolver.AuthorizationRequest(
                "perch.telemetry.start_group",
                "plugin:perch",
                "service",
                "event-manager-app-1",
                SecurityContext.CredentialType.API_KEY,
                null,
                null,
                "raw-api-key"));

        assertTrue(authorized);
        assertEquals(List.of(SecurityServiceContract.AUTHORIZE_SERVICE_CALL), engine.serviceTypes);
        assertEquals(List.of("plugin:perch"), engine.securedItems);
        assertEquals(List.of("perch.telemetry.start_group"), engine.requestedServiceTypes);
        assertEquals(List.of("api_key"), engine.credentialKinds);
    }

    @Test
    void authorizationResolverDoesNotCacheExpiringApiKeys() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot());
        DbBackedSecurityAuthorizationResolver resolver =
                new DbBackedSecurityAuthorizationResolver(engine, securityDecisionCache());
        SecurityAuthorizationResolver.AuthorizationRequest request =
                new SecurityAuthorizationResolver.AuthorizationRequest(
                        "perch.telemetry.start_group",
                        "plugin:perch",
                        "service",
                        "event-manager-app-1",
                        SecurityContext.CredentialType.API_KEY,
                        null,
                        null,
                        "raw-api-key");

        resolver.authorize(request);
        resolver.authorize(request);

        assertEquals(List.of(
                SecurityServiceContract.AUTHORIZE_SERVICE_CALL,
                SecurityServiceContract.AUTHORIZE_SERVICE_CALL), engine.serviceTypes);
    }

    @Test
    void authorizationResolverStillCachesBearerDecisions() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot());
        DbBackedSecurityAuthorizationResolver resolver =
                new DbBackedSecurityAuthorizationResolver(engine, securityDecisionCache());
        SecurityAuthorizationResolver.AuthorizationRequest request =
                new SecurityAuthorizationResolver.AuthorizationRequest(
                        "perch.telemetry.start_group",
                        "plugin:perch",
                        "service",
                        "event-manager-app-1",
                        SecurityContext.CredentialType.BEARER,
                        "keycloak-subject-1",
                        "user@example.com",
                        null);

        resolver.authorize(request);
        resolver.authorize(request);

        assertEquals(List.of(SecurityServiceContract.AUTHORIZE_SERVICE_CALL), engine.serviceTypes);
    }

    @Test
    void authorizationResolverAllowsEveryArrowAdminWithinSingleAuthorizationCall() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot(), List.of(), true);
        DbBackedSecurityAuthorizationResolver resolver = new DbBackedSecurityAuthorizationResolver(engine);

        SecurityAuthorizationResolver.AuthorizationResult result = resolver.authorize(
                new SecurityAuthorizationResolver.AuthorizationRequest(
                        "perch.telemetry.start_group",
                        "plugin:perch",
                        "service",
                        "event-manager-app-1",
                        SecurityContext.CredentialType.API_KEY,
                        null,
                        null,
                        "raw-api-key"));

        assertTrue(result.authorized());
        assertTrue(result.everyArrowAdmin());
        assertEquals(List.of(SecurityServiceContract.AUTHORIZE_SERVICE_CALL), engine.serviceTypes);
        assertEquals(List.of("plugin:perch"), engine.securedItems);
        assertTrue(engine.internalSecurityMarkers.stream().allMatch(Boolean::booleanValue));
    }

    @Test
    void authorizationResolverFailsClosedWhenAuthorizeServiceCallIsUnavailable() throws Exception {
        CapturingEngine engine = new CapturingEngine(
                createSecurityPluginRoot(),
                List.of("plugin:perch"),
                false,
                true);
        DbBackedSecurityAuthorizationResolver resolver = new DbBackedSecurityAuthorizationResolver(engine);

        boolean authorized = resolver.isAuthorized(new SecurityAuthorizationResolver.AuthorizationRequest(
                "perch.telemetry.start_group",
                "plugin:perch",
                "service",
                "event-manager-app-1",
                SecurityContext.CredentialType.API_KEY,
                null,
                null,
                "raw-api-key"));

        assertFalse(authorized);
        assertEquals(List.of(SecurityServiceContract.AUTHORIZE_SERVICE_CALL), engine.serviceTypes);
        assertTrue(engine.securedItems.isEmpty());
    }

    @Test
    void authorizationResolverCallsSecurityRegistryFunctionsThroughServiceCallExecute() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot());
        DbBackedSecurityAuthorizationResolver resolver = new DbBackedSecurityAuthorizationResolver(engine);

        boolean apiKeyAuthorized = resolver.isAuthorized(new SecurityAuthorizationResolver.AuthorizationRequest(
                "perch.telemetry.start_group",
                "perch.telemetry.start_group",
                "service",
                "perch-app-1",
                SecurityContext.CredentialType.API_KEY,
                null,
                null,
                "raw-api-key"));
        boolean bearerAuthorized = resolver.isAuthorized(new SecurityAuthorizationResolver.AuthorizationRequest(
                "perch.telemetry.start_group",
                "perch.telemetry.start_group",
                "service",
                "perch-app-1",
                SecurityContext.CredentialType.BEARER,
                "auth0|user-1",
                null,
                null));

        assertTrue(apiKeyAuthorized);
        assertTrue(bearerAuthorized);
        assertEquals(List.of(
                SecurityServiceContract.AUTHORIZE_SERVICE_CALL,
                SecurityServiceContract.AUTHORIZE_SERVICE_CALL), engine.serviceTypes);
        assertEquals(List.of("api_key", "ux_session"), engine.credentialKinds);
        assertTrue(engine.internalSecurityMarkers.stream().allMatch(Boolean::booleanValue));
    }

    @Test
    void apiKeyAuthorizationResultCarriesResolvedPrincipalFromSecurityFunction() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot());
        DbBackedSecurityAuthorizationResolver resolver = new DbBackedSecurityAuthorizationResolver(engine);

        SecurityAuthorizationResolver.AuthorizationResult result = resolver.authorize(
                new SecurityAuthorizationResolver.AuthorizationRequest(
                        "browbot.dispatch",
                        "browbot.dispatch",
                        "service",
                        "browbot-app-1",
                        SecurityContext.CredentialType.API_KEY,
                        null,
                        null,
                        "raw-api-key"));

        assertTrue(result.authorized());
        assertTrue(result.authenticated());
        assertEquals("api-principal-1", result.principalId());
        assertEquals("api-customer-1", result.customerId());
        assertEquals("browbot-app-1", result.consoleId());
        assertEquals(List.of(SecurityServiceContract.AUTHORIZE_SERVICE_CALL), engine.serviceTypes);
    }

    @Test
    void authorizationResolverPassesCustomerHintInAuthorizationEnvelope() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot());
        DbBackedSecurityAuthorizationResolver resolver = new DbBackedSecurityAuthorizationResolver(engine);

        boolean authorized = resolver.isAuthorized(new SecurityAuthorizationResolver.AuthorizationRequest(
                "browbot.dispatch",
                "browbot.dispatch",
                "service",
                "browbot-app-1",
                SecurityContext.CredentialType.API_KEY,
                null,
                null,
                "raw-api-key",
                "customer-hint-1"));

        assertTrue(authorized);
        assertEquals(List.of("customer-hint-1"), engine.customerIdHints);
    }

    @Test
    void authorizationResolverPassesProjectScopeInAuthorizationEnvelope() throws Exception {
        CapturingEngine engine = new CapturingEngine(createSecurityPluginRoot());
        DbBackedSecurityAuthorizationResolver resolver = new DbBackedSecurityAuthorizationResolver(engine);
        SecurityAuthorizationResolver.AuthorizationRequest request = projectScopedAuthorizationRequest();
        Assumptions.assumeTrue(request != null,
                "Published Event Manager API does not expose project scope yet");

        boolean authorized = resolver.isAuthorized(request);

        assertTrue(authorized);
        assertEquals(List.of("project-1"), engine.projectIds);
    }

    private SecurityAuthorizationResolver.AuthorizationRequest projectScopedAuthorizationRequest() throws Exception {
        try {
            return SecurityAuthorizationResolver.AuthorizationRequest.class.getConstructor(
                            String.class,
                            String.class,
                            String.class,
                            String.class,
                            SecurityContext.CredentialType.class,
                            String.class,
                            String.class,
                            String.class,
                            String.class,
                            String.class)
                    .newInstance(
                            "console.query_dispatch",
                            "security.access_control.project_role_assignment_list",
                            "service",
                            "console-1",
                            SecurityContext.CredentialType.BEARER,
                            "oidc|principal-1",
                            "principal@example.com",
                            null,
                            "customer-1",
                            "project-1");
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private Path createSecurityPluginRoot() throws Exception {
        Path pluginsRoot = Files.createTempDirectory("ea-security-resolver-plugin");
        Path securityDir = pluginsRoot.resolve("security");
        Files.createDirectories(securityDir);
        Files.writeString(securityDir.resolve("schema_registry.json"), """
                {
                  "schema": {
                    "database": "EveryArrow",
                    "name": "app_security"
                  },
                  "services": [
                    {
                      "database": "EveryArrow",
                      "schema": "app_security",
                      "function": "authorize_service_call",
                      "serviceType": "security.access_control.authorize_service_call",
                      "httpMethod": "POST",
                      "routePath": "/security-test/authorize-service-call",
                      "annotations": {
                        "call": {
                          "applicationKey": "SECURITY"
                        },
                        "secured": {
                          "roles": ["system"],
                          "scopes": ["security:read"]
                        }
                      }
                    },
                    {
                      "database": "EveryArrow",
                      "schema": "app_security",
                      "function": "resolve_principal",
                      "serviceType": "security.access_control.resolve_principal",
                      "httpMethod": "POST",
                      "routePath": "/security-test/resolve-principal",
                      "annotations": {
                        "call": {
                          "applicationKey": "SECURITY"
                        },
                        "secured": {
                          "roles": ["system"],
                          "scopes": ["security:read"]
                        }
                      }
                    },
                    {
                      "database": "EveryArrow",
                      "schema": "app_security",
                      "function": "check_api_key_access",
                      "serviceType": "security.access_control.check_api_key_access",
                      "httpMethod": "POST",
                      "routePath": "/security-test/check-api-key-access",
                      "annotations": {
                        "call": {
                          "applicationKey": "SECURITY"
                        },
                        "secured": {
                          "roles": ["system"],
                          "scopes": ["security:write"]
                        }
                      }
                    },
                    {
                      "database": "EveryArrow",
                      "schema": "app_security",
                      "function": "check_user_access",
                      "serviceType": "security.access_control.check_user_access",
                      "httpMethod": "POST",
                      "routePath": "/security-test/check-user-access",
                      "annotations": {
                        "call": {
                          "applicationKey": "SECURITY"
                        },
                        "secured": {
                          "roles": ["system"],
                          "scopes": ["security:write"]
                        }
                      }
                    }
                  ]
                }
                """, StandardCharsets.UTF_8);
        return pluginsRoot;
    }

    private SecurityDecisionCache securityDecisionCache() {
        return new SecurityDecisionCache(
                true,
                new BoundedTtlCache<>(CachePolicy.of(10, Duration.ofSeconds(1))),
                new BoundedTtlCache<>(CachePolicy.of(10, Duration.ofSeconds(1))));
    }

    private static final class CapturingEngine extends Engine {
        private final PluginManager pluginManager;
        private final List<String> serviceTypes = new ArrayList<>();
        private final List<String> securedItems = new ArrayList<>();
        private final List<String> requestedServiceTypes = new ArrayList<>();
        private final List<String> credentialKinds = new ArrayList<>();
        private final List<String> customerIdHints = new ArrayList<>();
        private final List<String> projectIds = new ArrayList<>();
        private final List<Boolean> internalSecurityMarkers = new ArrayList<>();
        private final List<String> authorizedSecuredItems;
        private final boolean everyArrowAdminAuthorized;
        private final boolean authorizationUnavailable;

        private CapturingEngine(Path pluginsRoot) {
            this(pluginsRoot, null);
        }

        private CapturingEngine(Path pluginsRoot, List<String> authorizedSecuredItems) {
            this(pluginsRoot, authorizedSecuredItems, false);
        }

        private CapturingEngine(Path pluginsRoot, List<String> authorizedSecuredItems, boolean everyArrowAdminAuthorized) {
            this(pluginsRoot, authorizedSecuredItems, everyArrowAdminAuthorized, false);
        }

        private CapturingEngine(Path pluginsRoot,
                                List<String> authorizedSecuredItems,
                                boolean everyArrowAdminAuthorized,
                                boolean authorizationUnavailable) {
            pluginManager = new SinglePluginManager(getRegistry(), pluginsRoot);
            this.authorizedSecuredItems = authorizedSecuredItems;
            this.everyArrowAdminAuthorized = everyArrowAdminAuthorized;
            this.authorizationUnavailable = authorizationUnavailable;
        }

        @Override
        public PluginManager getPluginManager() {
            return pluginManager;
        }

        @Override
        public ServiceCallResponse execute(ServiceCall call) {
            serviceTypes.add(call.getType());
            Object marker = call.getMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA);
            internalSecurityMarkers.add(Boolean.TRUE.equals(marker));

            JsonObject result = new JsonObject();
            if (SecurityServiceContract.AUTHORIZE_SERVICE_CALL.equals(call.getType())) {
                if (authorizationUnavailable) {
                    throw new IllegalStateException("authorize_service_call unavailable");
                }
                String securedItem = stringValue(call.getParams(), "secured_item");
                String serviceType = stringValue(call.getParams(), "service_type");
                JsonObject credential = call.getParams().getAsJsonObject("credential");
                String credentialKind = stringValue(credential, "credential_kind");
                securedItems.add(securedItem);
                requestedServiceTypes.add(serviceType);
                credentialKinds.add(credentialKind);
                String customerIdHint = stringValue(call.getParams(), "customer_id_hint");
                if (customerIdHint != null) {
                    customerIdHints.add(customerIdHint);
                }
                String projectId = stringValue(call.getParams(), "project_id");
                if (projectId != null) {
                    projectIds.add(projectId);
                }

                result.addProperty("authenticated", true);
                result.addProperty("authorized", everyArrowAdminAuthorized
                        || authorizedSecuredItems == null
                        || authorizedSecuredItems.contains(securedItem)
                        || authorizedSecuredItems.contains(serviceType));
                result.addProperty("value", result.get("authorized").getAsBoolean());
                result.addProperty("everyarrow_admin", everyArrowAdminAuthorized);
                if (everyArrowAdminAuthorized) {
                    result.addProperty("principal_id", "everyarrow-admin-principal-1");
                    result.addProperty("customer_id", "everyarrow-admin-customer-1");
                    result.addProperty("console_id", call.getParams().get("console_id").getAsString());
                    result.addProperty("role_key", SecurityServiceContract.EVERYARROW_ADMIN_ROLE_KEY);
                } else if ("api_key".equals(credentialKind)) {
                    result.addProperty("principal_id", "api-principal-1");
                    result.addProperty("customer_id", "api-customer-1");
                    result.addProperty("console_id", call.getParams().get("console_id").getAsString());
                } else {
                    result.addProperty("principal_id", "bearer-principal-1");
                    result.addProperty("customer_id", "bearer-customer-1");
                    result.addProperty("console_id", call.getParams().get("console_id").getAsString());
                }
            } else if (SecurityServiceContract.RESOLVE_PRINCIPAL.equals(call.getType())) {
                result.addProperty("principal_id", "principal-1");
                result.addProperty("customer_id", "customer-1");
            } else if (SecurityServiceContract.CHECK_EVERYARROW_ADMIN_ACCESS.equals(call.getType())) {
                if (authorizationUnavailable) {
                    throw new IllegalStateException("EveryArrow Admin check unavailable");
                }
                result.addProperty("authenticated", true);
                result.addProperty("value", everyArrowAdminAuthorized);
                if (everyArrowAdminAuthorized) {
                    result.addProperty("principal_id", "everyarrow-admin-principal-1");
                    result.addProperty("customer_id", "everyarrow-admin-customer-1");
                    result.addProperty("console_id", call.getParams().get("console_id").getAsString());
                    result.addProperty("role_key", SecurityServiceContract.EVERYARROW_ADMIN_ROLE_KEY);
                }
            } else {
                String securedItem = call.getParams().has("secured_item")
                        ? call.getParams().get("secured_item").getAsString()
                        : null;
                securedItems.add(securedItem);
                result.addProperty("value", authorizedSecuredItems == null
                        || authorizedSecuredItems.contains(securedItem));
                if (SecurityServiceContract.CHECK_API_KEY_ACCESS.equals(call.getType())) {
                    result.addProperty("authenticated", true);
                    result.addProperty("principal_id", "api-principal-1");
                    result.addProperty("customer_id", "api-customer-1");
                    result.addProperty("console_id", call.getParams().get("console_id").getAsString());
                }
            }

            return ServiceCallResponse.ok(call.getType(), result, 0);
        }

        private String stringValue(JsonObject object, String key) {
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

    private static final class SinglePluginManager extends PluginManager {
        private final LoadedPlugin securityPlugin;

        private SinglePluginManager(ServiceRegistry registry, Path pluginsRoot) {
            super(registry);
            Path securityDir = pluginsRoot.resolve("security");
            PluginDescriptor descriptor = new PluginDescriptor("security", securityDir.toFile());
            PluginClassLoader classLoader = new PluginClassLoader(new java.net.URL[0],
                    DbBackedSecurityResolverTest.class.getClassLoader());
            securityPlugin = new LoadedPlugin(descriptor, classLoader);
            securityPlugin.addServiceRegistrySource(PluginServiceRegistrySource.file(
                    securityDir.resolve("schema_registry.json")));
        }

        @Override
        public Optional<LoadedPlugin> getLoadedPlugin(String pluginId) {
            if ("security".equals(pluginId)) {
                return Optional.of(securityPlugin);
            }

            return Optional.empty();
        }
    }
}
