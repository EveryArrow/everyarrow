package com.everyarrow.eventengine.tests.routing;

import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.tests.EngineHarness;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import static org.junit.jupiter.api.Assertions.*;

class ContractQueryHttpTest {
    @Test
    void routesDeclaredListsOverHttpAndRejectsMalformedObjects() throws Exception {
        try (var harness = EngineHarness.start(); var client = HttpClient.newHttpClient()) {
            var definition = new ServiceCallDefinition();
            definition.setServiceType("tests.contract.query");
            definition.setSource("core:test");
            definition.annotations = new ServiceCallDefinition.Annotations();
            definition.annotations.call = new ServiceCallDefinition.CallMeta();
            definition.annotations.call.open = true;
            definition.annotations.requestSchema = JsonParser.parseString("""
                    {"type":"object","properties":{"ids":{"type":"array","items":{"type":"object"}},
                    "page":{"type":"integer"},"filter.active":{"type":["boolean","null"]}}}
                    """).getAsJsonObject();
            var route = new ServiceCallDefinition.RestRouteMeta();
            route.method = "GET";
            route.path = "/tests/contract-query";
            definition.setRestRoute(route);
            harness.getEngine().getRegistry().register(definition.getServiceType(),
                    (params, type, source) -> params.deepCopy(), definition);
            String base = harness.getBaseUrl() + route.path;
            var empty = send(client, base + "?ids=%5B%5D");
            assertEquals(200, empty.statusCode());
            assertEquals("[]", JsonParser.parseString(empty.body()).getAsJsonObject().get("ids").toString());
            var composite = send(client, base + "?ids=%7B%22id%22%3A7%2C%22part%22%3A%22x%26y%22%7D");
            assertEquals(200, composite.statusCode());
            assertEquals(JsonParser.parseString("[{\"id\":7,\"part\":\"x&y\"}]"),
                    JsonParser.parseString(composite.body()).getAsJsonObject().get("ids"));
            var invalid = send(client, base + "?ids=not-json");
            assertEquals(400, invalid.statusCode());
            assertFalse(invalid.body().contains("not-json"));
            var typed = send(client, base + "?page=2&filter.active=false");
            assertEquals(200, typed.statusCode());
            var typedBody = JsonParser.parseString(typed.body()).getAsJsonObject();
            assertTrue(typedBody.getAsJsonPrimitive("page").isNumber());
            assertTrue(typedBody.getAsJsonPrimitive("filter.active").isBoolean());
            for (String query : java.util.List.of("page=1.5", "page=bad", "page=1&page=2", "filter.active=yes")) {
                assertEquals(400, send(client, base + "?" + query).statusCode(), query);
            }
            var protectedDefinition = new ServiceCallDefinition();
            protectedDefinition.setServiceType("tests.contract.protected");
            protectedDefinition.setSource("core:test");
            protectedDefinition.annotations = new ServiceCallDefinition.Annotations();
            protectedDefinition.annotations.requestSchema = definition.annotations.requestSchema.deepCopy();
            var protectedRoute = new ServiceCallDefinition.RestRouteMeta();
            protectedRoute.method = "GET";
            protectedRoute.path = "/tests/contract-protected";
            protectedDefinition.setRestRoute(protectedRoute);
            var executed = new java.util.concurrent.atomic.AtomicBoolean();
            harness.getEngine().getRegistry().register(protectedDefinition.getServiceType(), (params, type, source) -> {
                executed.set(true);
                return params.deepCopy();
            }, protectedDefinition);
            var denied = send(client, harness.getBaseUrl() + protectedRoute.path + "?ids=%5B%5D");
            assertEquals(401, denied.statusCode());
            assertFalse(executed.get());
        }
    }

    private static HttpResponse<String> send(HttpClient client, String url) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
