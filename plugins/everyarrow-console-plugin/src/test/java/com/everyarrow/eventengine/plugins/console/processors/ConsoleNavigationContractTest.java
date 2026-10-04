package com.everyarrow.eventengine.plugins.console.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ConsoleNavigationContractTest {

    @Test
    void dispatchAllowsCanonicalAndCompatibilityNavigationOperations() throws Exception {
        ConsoleDispatchHandler handler = new ConsoleDispatchHandler(new Engine());
        Method method = ConsoleDispatchHandler.class.getDeclaredMethod("isAllowedDispatchType", String.class);
        method.setAccessible(true);

        assertEquals(true, method.invoke(handler, "get_console_navigation_items"));
        assertEquals(true, method.invoke(handler, "update_console_navigation_item"));
        assertEquals(true, method.invoke(handler, "get_applications"));
        assertEquals(true, method.invoke(handler, "update_application"));
    }

    @Test
    void dispatchAllowsConnectionManifestImportEvent() throws Exception {
        ConsoleDispatchHandler handler = new ConsoleDispatchHandler(new Engine());
        Method method = ConsoleDispatchHandler.class.getDeclaredMethod("isAllowedDispatchType", String.class);
        method.setAccessible(true);

        assertEquals(true, method.invoke(handler, "import_connection_manifest"));
    }

    @Test
    void menuOrderMustBeANonNegativeInteger() throws Exception {
        Method method = ConsoleDispatchHandler.class.getDeclaredMethod(
                "requiredNonNegativeInteger", JsonObject.class, String.class);
        method.setAccessible(true);

        JsonObject valid = new JsonObject();
        valid.addProperty("menu_order", 12);
        assertEquals(12, method.invoke(null, valid, "menu_order"));

        assertValidationMessage(method, "-1", "menu_order must be zero or greater");
        assertValidationMessage(method, "1.5", "menu_order must be an integer");
        assertValidationMessage(method, "not-a-number", "menu_order must be an integer");
    }

    private static void assertValidationMessage(Method method, String value, String message) throws Exception {
        JsonObject params = new JsonObject();
        params.addProperty("menu_order", value);

        try {
            method.invoke(null, params, "menu_order");
            fail("Expected navigation validation to fail");
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            assertInstanceOf(IllegalArgumentException.class, cause);
            assertTrue(cause.getMessage().contains(message));
        }
    }
}
