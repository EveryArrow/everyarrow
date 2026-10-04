package com.everyarrow.eventengine.tests.routing;

import com.everyarrow.eventengine.core.hooks.*;
import com.everyarrow.eventengine.core.services.runtime.GenericProcessHandler;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.services.DatabaseConnectionResolver;
import com.everyarrow.eventengine.tests.EngineHarness;
import com.everyarrow.utilities.db.MetadataUtils;
import com.everyarrow.utilities.templates.providers.postgres.procedures.insert.InsertProvider;
import com.everyarrow.utilities.templates.providers.postgres.procedures.select.SelectProvider;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.*;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Real HTTP, production SecurityHook and SQL execution; identity verification is an explicit test fixture. */
class AuthenticatedGeneratedDatabaseHttpTest {
    @Test void authenticatedArraysAndFilteredReadsReachOnlyTheBoundDatabase() throws Exception {
        String jdbc = System.getenv("FOUNDRY_TEST_JDBC_URL");
        assumeTrue(jdbc != null && !jdbc.isBlank(), "Requires approved disposable PostgreSQL");
        String user = System.getenv("FOUNDRY_TEST_DB_USER"), password = System.getenv("FOUNDRY_TEST_DB_PASSWORD");
        String schema = "foundry_auth_" + UUID.randomUUID().toString().replace("-", "");
        try (var setup = DriverManager.getConnection(jdbc, user, password); var sql = setup.createStatement()) {
            sql.execute("CREATE SCHEMA " + schema);
            try (var harness = EngineHarness.start(); var client = HttpClient.newHttpClient()) {
                sql.execute("SET search_path=" + schema + ",public");
                sql.execute("CREATE TABLE items(id integer PRIMARY KEY,customer_id text NOT NULL,label text DEFAULT 'default')");
                var metadata = MetadataUtils.getTableMetadata(setup, schema, "items");
                sql.execute(InsertProvider.generateWithParents(metadata, "items", null, List.of()));
                sql.execute(SelectProvider.generateSelectPage(metadata, schema, "items", null));
                var context = harness.getEngine().getPluginContext();
                installIdentityFixture(context.getService(SecurityProviderRegistry.class));
                context.registerService(DatabaseConnectionResolver.class, (reference, database) -> {
                    assertEquals("selected-connection", reference);
                    assertEquals(setup.getCatalog(), database);
                    return DriverManager.getConnection(jdbc, user, password);
                });
                register(harness, setup.getCatalog(), schema, "items_insert", "POST", "/tests/auth-insert");
                register(harness, setup.getCatalog(), schema, "items_select_all_with_filters", "GET", "/tests/auth-page");
                String insertUrl = harness.getBaseUrl() + "/tests/auth-insert";
                var inserted = client.send(HttpRequest.newBuilder(URI.create(insertUrl))
                        .header("x-api-key", "fixture-key").header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("[{\"id\":1,\"customer_id\":\"business\"},{\"id\":2,\"customer_id\":\"other\",\"label\":null}]"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, inserted.statusCode(), inserted.body());
                var page = client.send(HttpRequest.newBuilder(URI.create(harness.getBaseUrl()
                                + "/tests/auth-page?page=1&page_size=20&filter.customer_id=business"))
                        .header("Authorization", "Bearer fixture-token").GET().build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, page.statusCode(), page.body());
                var data = JsonParser.parseString(page.body()).getAsJsonObject().getAsJsonArray("data");
                assertEquals(1, data.size());
                assertEquals("business", data.get(0).getAsJsonObject().get("customer_id").getAsString());
                assertEquals("default", data.get(0).getAsJsonObject().get("label").getAsString());
                var invalid = client.send(HttpRequest.newBuilder(URI.create(insertUrl))
                        .header("x-api-key", "fixture-key").header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("[]")).build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(400, invalid.statusCode(), invalid.body());
                var denied = client.send(HttpRequest.newBuilder(URI.create(insertUrl))
                        .header("x-api-key", "wrong-key").header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"id\":3,\"customer_id\":\"denied\"}"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertTrue(denied.statusCode() == 401 || denied.statusCode() == 403, denied.body());
                try (var rows = sql.executeQuery("SELECT count(*) FROM items")) {
                    assertTrue(rows.next()); assertEquals(2, rows.getInt(1));
                }
            } finally { sql.execute("DROP SCHEMA " + schema + " CASCADE"); }
        }
    }

    private static void register(EngineHarness harness, String database, String schema, String function,
                                 String method, String path) {
        var annotations = new ServiceCallDefinition.Annotations();
        annotations.databaseConnection = "selected-connection";
        annotations.call = new ServiceCallDefinition.CallMeta();
        annotations.call.applicationKey = "TESTS";
        annotations.secured = new ServiceCallDefinition.SecuredMeta();
        annotations.secured.customerId = "registry-customer";
        annotations.secured.projectId = "registry-project";
        var definition = ServiceCallDefinition.fromDb("foundry.tests." + function, database, schema, function,
                method, path, function, "json", annotations);
        harness.getEngine().getRegistry().register(definition.getServiceType(),
                new GenericProcessHandler(harness.getEngine()), definition);
    }

    private static void installIdentityFixture(SecurityProviderRegistry registry) {
        var principal = new SecurityPrincipalResolver.ResolvedPrincipal("test-principal", "identity-customer");
        registry.install(token -> {
            if (!"fixture-token".equals(token)) throw new SecurityAuthenticationException("Invalid fixture token");
            return new SecurityBearerTokenVerifier.VerifiedBearerToken("test-subject");
        }, new SecurityPrincipalResolver() {
            public ResolvedPrincipal resolveByAuthProviderId(String value) { return principal; }
            public ResolvedPrincipal resolveByEmail(String value) { return principal; }
            public ResolvedPrincipal resolveByApiKey(String value) { return "fixture-key".equals(value) ? principal : new ResolvedPrincipal(null, null); }
        }, new SecurityAuthorizationResolver() {
            public boolean isAuthorized(AuthorizationRequest request) { return authorize(request).authorized(); }
            public AuthorizationResult authorize(AuthorizationRequest request) {
                assertEquals("registry-customer", request.customerIdHint());
                assertEquals("registry-project", request.targetProjectId());
                boolean allowed = "fixture-key".equals(request.apiKey()) || "test-subject".equals(request.authProviderId());
                return new AuthorizationResult(allowed, allowed, allowed ? "test-principal" : null,
                        allowed ? "identity-customer" : null, null, false);
            }
        });
    }
}
