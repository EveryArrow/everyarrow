package com.everyarrow.eventengine.plugins.console.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlatformConfigurationServiceTest {
    @Test void usesTheScopedPolicyAndTrustedIdentityForBothAllowedAndDeniedActors() throws Exception {
        var actor = new com.everyarrow.eventengine.core.services.runtime.SecurityContext();
        actor.setAuthenticated(true);
        actor.setPrincipalId("00000000-0000-4000-8000-000000000001");
        assertDoesNotThrow(() -> PlatformConfigurationService.requireAdministrator(policyConnection(true, actor.getPrincipalId()), actor));
        assertThrows(com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException.class,
                () -> PlatformConfigurationService.requireAdministrator(policyConnection(false, actor.getPrincipalId()), actor));
    }

    private static java.sql.Connection policyConnection(boolean allowed, String principal) {
        java.sql.ResultSet result = proxy(java.sql.ResultSet.class, (ignored, method, args) -> switch (method.getName()) {
            case "next" -> true;
            case "getString" -> "{\"authorized\":" + allowed + "}";
            case "close" -> null;
            default -> throw new UnsupportedOperationException(method.getName());
        });
        java.sql.PreparedStatement query = proxy(java.sql.PreparedStatement.class, (ignored, method, args) -> {
            if (method.getName().equals("setString")) {
                var identity = com.google.gson.JsonParser.parseString((String) args[1]).getAsJsonObject();
                assertEquals(principal, identity.get("principal_id").getAsString());
                assertEquals(1, identity.size());
                return null;
            }
            return switch (method.getName()) {
                case "executeQuery" -> result;
                case "close" -> null;
                default -> throw new UnsupportedOperationException(method.getName());
            };
        });
        return proxy(java.sql.Connection.class, (ignored, method, args) -> {
            assertEquals("prepareStatement", method.getName());
            assertEquals("SELECT app_security.check_platform_configuration_access(?::json)", args[0]);
            return query;
        });
    }

    private static <T> T proxy(Class<T> type, java.lang.reflect.InvocationHandler handler) {
        return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    @Test void rejectsUnauthenticatedOrMissingActorsBeforeAnyDatabaseAccess() {
        assertThrows(com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException.class,
                () -> PlatformConfigurationService.requireAdministrator(null, null));
        var forged = new com.everyarrow.eventengine.core.services.runtime.SecurityContext();
        forged.setPrincipalId("00000000-0000-0000-0000-000000000001");
        assertThrows(com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException.class,
                () -> PlatformConfigurationService.requireAdministrator(null, forged));
    }
    @Test void rejectsInvalidTypedAndUnsafeValues() {
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validatePublicConsoleField("VITE_QUERY_PATH", "//another-host/query"));
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validatePublicConsoleField("VITE_EVENT_MANAGER_SURFACE", "unknown"));
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validate("1.2", "integer", 1L, 10L));
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validate("11", "integer", 1L, 10L));
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validate("yes", "boolean", null, null));
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validate("/workspace/../secrets", "path", null, null));
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validate("https://user:pass@example.com", "url", null, null));
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validate("*", "origins", null, null));
        assertThrows(IllegalArgumentException.class, () -> PlatformConfigurationService.validate("hello\nworld", "text", null, null));
    }

    @Test void acceptsSupportedDockerValues() {
        assertDoesNotThrow(() -> PlatformConfigurationService.validate("4", "integer", 1L, 1024L));
        assertDoesNotThrow(() -> PlatformConfigurationService.validate("/workspace/artifacts", "path", null, null));
        assertDoesNotThrow(() -> PlatformConfigurationService.validate("", "url", null, null));
        assertDoesNotThrow(() -> PlatformConfigurationService.validate("https://console.example.com", "origins", null, null));
    }
}
