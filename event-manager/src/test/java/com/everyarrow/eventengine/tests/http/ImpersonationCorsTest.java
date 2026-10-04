package com.everyarrow.eventengine.tests.http;

import com.everyarrow.eventengine.core.adapters.external.http.JettyRestUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ImpersonationCorsTest {
    @Test
    void preflightAllowsSessionHeadersButDoesNotReflectUnrecognizedHeaders() throws Exception {
        Map<String, String> headers = new HashMap<>();
        HttpServletRequest request = (HttpServletRequest) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletRequest.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getHeader")) {
                        return switch ((String) args[0]) {
                            case "Origin" -> "http://localhost:3000";
                            case "Access-Control-Request-Headers" ->
                                    "authorization, x-everyarrow-impersonation, x-everyarrow-impersonation-request, x-spoofed-principal";
                            default -> null;
                        };
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        HttpServletResponse response = (HttpServletResponse) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletResponse.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setHeader")) {
                        headers.put((String) args[0], (String) args[1]);
                        return null;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        assertFalse(JettyRestUtils.rejectDisallowedOrigin(request, response));
        assertEquals("http://localhost:3000", headers.get("Access-Control-Allow-Origin"));
        String allowed = headers.get("Access-Control-Allow-Headers");
        assertTrue(allowed.contains("X-EveryArrow-Impersonation"));
        assertTrue(allowed.contains("X-EveryArrow-Impersonation-Request"));
        assertFalse(allowed.contains("spoofed"));
    }
}
