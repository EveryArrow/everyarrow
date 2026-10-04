package com.everyarrow.eventengine.plugins.foundry;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryActiveRegistryPolicy;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionPolicy;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryApiKeyPolicy;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryJsonServiceRegistryWriter;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryPostgresHelper;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryPostmanCollectionGenerator;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundryRequestScope;
import com.everyarrow.eventengine.plugins.foundry.domain.FoundrySqlFunctionGenerator;
import com.everyarrow.eventengine.plugins.foundry.processors.FoundryEventHandler;
import com.everyarrow.eventengine.plugins.foundry.processors.FoundryQueryHandler;
import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.everyarrow.utilities.db.MetadataUtils;
import com.everyarrow.utilities.templates.providers.postgres.procedures.delete.DeleteTemplateParameterGenerator;
import com.everyarrow.utilities.templates.providers.postgres.procedures.update.UpdateTemplateParameterGenerator;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoundryGenerationArtifactsTest {

    @Test
    void projectPluginKeepsSiblingSurfacesAndCustomFiles() throws Exception {
        Engine engine = new Engine(tempDir.resolve("plugins").toFile());
        var handler = new FoundryEventHandler(engine);
        String project = java.util.UUID.randomUUID().toString();
        String first = java.util.UUID.randomUUID().toString(), second = java.util.UUID.randomUUID().toString();
        var publish = FoundryEventHandler.class.getDeclaredMethod("publishActiveRegistry",
                String.class, String.class, String.class, String.class, String.class);
        publish.setAccessible(true);
        Path source = tempDir.resolve("source.json");
        FoundryJsonServiceRegistryWriter.write(source, List.of(endpoint("test", "public", "first", "test.public.first",
                "GET", "/project/first", "First", "SELECT 1", "json")));
        var firstResult = (JsonObject) publish.invoke(handler, project, first, "Project", "test", Files.readString(source));
        FoundryJsonServiceRegistryWriter.write(source, List.of(endpoint("test", "public", "second", "test.public.second",
                "GET", "/project/second", "Second", "SELECT 1", "json")));
        var secondResult = (JsonObject) publish.invoke(handler, project, second, "Project", "test", Files.readString(source));
        assertEquals(firstResult.get("plugin_id"), secondResult.get("plugin_id"));
        Path firstFile = Path.of(firstResult.get("registry_file").getAsString());
        Path secondFile = Path.of(secondResult.get("registry_file").getAsString());
        assertTrue(Files.exists(firstFile)); assertTrue(Files.exists(secondFile));
        FoundryJsonServiceRegistryWriter.write(source, List.of(endpoint("test", "public", "first_new", "test.public.first_new",
                "GET", "/project/first-new", "First new", "SELECT 1", "json")));
        publish.invoke(handler, project, first, "Renamed Project", "test", Files.readString(source));
        assertNotNull(engine.getRegistry().findRestRoute("GET", "/project/second"));
        assertNotNull(engine.getRegistry().findRestRoute("GET", "/project/first-new"));
        assertEquals(null, engine.getRegistry().findRestRoute("GET", "/project/first"));
        Path extension = firstFile.getParent().resolve("custom.txt");
        Files.writeString(extension, "customer-owned extension");
        var archive = FoundryEventHandler.class.getDeclaredMethod("removeActivePlugin", String.class);
        archive.setAccessible(true);
        archive.invoke(handler, project);
        assertEquals("customer-owned extension", Files.readString(extension));
        assertFalse(Files.exists(firstFile)); assertFalse(Files.exists(secondFile));
    }

    @TempDir
    Path tempDir;

    @Test
    void writesRegistryAndPostmanArtifactsForGeneratedEndpoints() throws Exception {
        List<DbDiscoveredService> endpoints = List.of(
                endpoint(
                        "marketing",
                        "contact",
                        "campaign_select_one",
                        "marketing.contact.campaign_select_one",
                        "GET",
                        "/campaign-select-one",
                        "Load one campaign by id",
                        "CREATE OR REPLACE FUNCTION contact.campaign_select_one(p_data json) RETURNS json LANGUAGE plpgsql AS $$ BEGIN RETURN row_to_json((SELECT t FROM (SELECT (p_data->>'id')::integer AS id) t)); END; $$;",
                        "json"),
                endpoint(
                        "marketing",
                        "contact",
                        "campaign_insert",
                        "marketing.contact.campaign_insert",
                        "POST",
                        "/campaign-insert",
                        "Insert campaign rows",
                        "CREATE OR REPLACE FUNCTION contact.campaign_insert(p_data json) RETURNS json LANGUAGE plpgsql AS $$ BEGIN INSERT INTO contact.campaign(id, name) SELECT x.id, x.name FROM json_to_recordset(p_data) AS x(\"id\" bigint, \"name\" text); RETURN json_build_object('status', 'success'); END; $$;",
                        "json")
        );

        Path registryPath = tempDir.resolve("service_registry_db.json");
        Path postmanPath = tempDir.resolve("postman.json");
        JsonObject selectSchema = JsonParser.parseString("""
                {"$schema":"https://json-schema.org/draft/2020-12/schema","type":"object",
                 "properties":{"id":{"type":"integer","format":"int32"}},
                 "required":["id"],
                 "additionalProperties":false}
                """).getAsJsonObject();
        Map<String, JsonObject> requestSchemas = Map.of(
                "contact.campaign_select_one", selectSchema);

        FoundryJsonServiceRegistryWriter.write(registryPath, endpoints, requestSchemas);
        FoundryPostmanCollectionGenerator.writeCollection(endpoints, postmanPath, requestSchemas);

        JsonArray registry = JsonParser.parseString(Files.readString(registryPath)).getAsJsonArray();
        assertEquals(2, registry.size());
        assertEquals("marketing.contact.campaign_select_one",
                registry.get(0).getAsJsonObject().get("serviceType").getAsString());
        assertFalse(registry.get(0).getAsJsonObject().has("definition"));
        assertFalse(registry.get(1).getAsJsonObject().has("definition"));
        assertEquals("integer", registry.get(0).getAsJsonObject()
                .getAsJsonObject("requestSchema")
                .getAsJsonObject("properties")
                .getAsJsonObject("id")
                .get("type").getAsString());

        JsonObject postman = JsonParser.parseString(Files.readString(postmanPath)).getAsJsonObject();
        assertEquals("EveryArrow Foundry Generated API", postman.getAsJsonObject("info").get("name").getAsString());
        assertEquals(2, postman.getAsJsonArray("item").size());
        assertTrue(Files.readString(postmanPath).contains("{{baseUrl}}/campaign-select-one"));
        assertTrue(Files.readString(postmanPath).contains("{{apiKey}}"));
        assertTrue(Files.readString(postmanPath).contains("campaign_insert"));
        assertEquals("campaign_insert", postman.getAsJsonArray("item").get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("campaign_select_one", postman.getAsJsonArray("item").get(1).getAsJsonObject().get("name").getAsString());
        String insertBody = postman.getAsJsonArray("item").get(0).getAsJsonObject()
                .getAsJsonObject("request").getAsJsonObject("body").get("raw").getAsString();
        JsonObject insertSample = JsonParser.parseString(insertBody).getAsJsonObject();
        assertTrue(insertSample.has("id"));
        assertTrue(insertSample.has("name"));
        assertFalse(insertSample.has("\"id\""));
        JsonObject selectRequest = postman.getAsJsonArray("item").get(1).getAsJsonObject()
                .getAsJsonObject("request");
        assertEquals("GET", selectRequest.get("method").getAsString());
        assertFalse(selectRequest.has("body"));
        JsonArray selectQuery = selectRequest.getAsJsonObject("url").getAsJsonArray("query");
        assertEquals("id", selectQuery.get(0).getAsJsonObject().get("key").getAsString());
        assertEquals("0", selectQuery.get(0).getAsJsonObject().get("value").getAsString());
        assertTrue(selectRequest.getAsJsonObject("url").get("raw").getAsString().endsWith("?id=0"));
    }

    @Test
    void postmanExamplesHandleNullableTypesInBodiesAndQueries() throws Exception {
        JsonObject schema = JsonParser.parseString("""
                {"type":"object","properties":{
                  "label":{"type":["string","null"]},
                  "quantity":{"type":["null","integer"]},
                  "tags":{"type":["array","null"],"items":{"type":"string"}}
                },"required":["quantity"],"additionalProperties":false}
                """).getAsJsonObject();
        List<DbDiscoveredService> endpoints = List.of(
                endpoint("test", "public", "items_insert", "test.public.items_insert", "POST",
                        "/items-insert", "Insert items", null, "json"),
                endpoint("test", "public", "items_select_all", "test.public.items_select_all", "GET",
                        "/items", "Read items", null, "json"));
        Path postmanPath = tempDir.resolve("nullable-postman.json");
        FoundryPostmanCollectionGenerator.writeCollection(endpoints, postmanPath,
                Map.of("public.items_insert", schema, "public.items_select_all", schema));
        JsonArray items = JsonParser.parseString(Files.readString(postmanPath)).getAsJsonObject().getAsJsonArray("item");
        JsonObject body = JsonParser.parseString(items.get(0).getAsJsonObject().getAsJsonObject("request")
                .getAsJsonObject("body").get("raw").getAsString()).getAsJsonObject();
        assertEquals("", body.get("label").getAsString());
        assertEquals(0, body.get("quantity").getAsInt());
        assertTrue(body.get("tags").isJsonArray());
        JsonObject getRequest = items.get(1).getAsJsonObject().getAsJsonObject("request");
        assertFalse(getRequest.has("body"));
        assertTrue(getRequest.getAsJsonObject("url").get("raw").getAsString().contains("quantity=0"));
    }

    @Test
    void writesSelectManyIdsAsRepeatedGetQueryParameters() throws Exception {
        DbDiscoveredService selectMany = endpoint(
                "marketing",
                "contact",
                "campaign_select_many",
                "marketing.contact.campaign_select_many",
                "GET",
                "/campaign-select-many",
                "Load campaigns by id",
                null,
                "json");
        JsonObject schema = JsonParser.parseString("""
                {"type":"object","properties":{"ids":{"type":"array","items":{"type":"integer"}}},
                 "required":["ids"],"additionalProperties":false}
                """).getAsJsonObject();
        Path postmanPath = tempDir.resolve("select-many-postman.json");

        FoundryPostmanCollectionGenerator.writeCollection(
                List.of(selectMany),
                postmanPath,
                Map.of("contact.campaign_select_many", schema));

        JsonObject request = JsonParser.parseString(Files.readString(postmanPath))
                .getAsJsonObject().getAsJsonArray("item").get(0).getAsJsonObject()
                .getAsJsonObject("request");
        assertFalse(request.has("body"));
        JsonArray query = request.getAsJsonObject("url").getAsJsonArray("query");
        assertEquals(2, query.size());
        assertEquals("ids", query.get(0).getAsJsonObject().get("key").getAsString());
        assertEquals("0", query.get(0).getAsJsonObject().get("value").getAsString());
        assertEquals("1", query.get(1).getAsJsonObject().get("value").getAsString());
        assertTrue(request.getAsJsonObject("url").get("raw").getAsString()
                .endsWith("?ids=0&ids=1"));

        schema.getAsJsonObject("properties").getAsJsonObject("ids").add("items", JsonParser.parseString("""
                {"type":"object","properties":{"id":{"type":"integer"},"part":{"type":"integer"}},
                 "required":["id","part"],"additionalProperties":false}
                """));
        FoundryPostmanCollectionGenerator.writeCollection(List.of(selectMany), postmanPath,
                Map.of("contact.campaign_select_many", schema));
        var compositeRequest = JsonParser.parseString(Files.readString(postmanPath)).getAsJsonObject()
                .getAsJsonArray("item").get(0).getAsJsonObject().getAsJsonObject("request");
        var compositeQuery = compositeRequest.getAsJsonObject("url").getAsJsonArray("query");
        assertEquals(1, compositeQuery.size());
        assertEquals(JsonParser.parseString("{\"id\":0,\"part\":0}"),
                JsonParser.parseString(compositeQuery.get(0).getAsJsonObject().get("value").getAsString()));
    }

    @Test
    void resolvesDatabaseNameFromPersistedRegistry() throws Exception {
        FoundryEventHandler handler = new FoundryEventHandler(null);
        Method method = FoundryEventHandler.class.getDeclaredMethod(
                "registryDatabaseName", String.class);
        method.setAccessible(true);

        assertEquals("AdventureWorks", method.invoke(handler, """
                [{"database":"AdventureWorks","schema":"humanresources","function":"department_select_all"}]
                """));
    }

    @Test
    void pluginManifestDeclaresRuntimeHealthContract() throws Exception {
        JsonObject manifest = readPluginManifest();

        JsonObject plugin = manifest.getAsJsonObject("plugin");
        assertEquals("com.everyarrow.eventengine.plugins.foundry.FoundryPlugin",
                plugin.get("backgroundClass").getAsString());
        assertEquals("get_supported_servers_with_properties",
                FoundryPlugin.HEALTH_SERVICE_TYPE);

        JsonArray requiredServices = plugin.getAsJsonObject("health").getAsJsonArray("requiredServices");
        JsonArray requiredConfig = plugin.getAsJsonObject("health").getAsJsonArray("requiredConfig");

        assertTrue(contains(requiredServices, "connector.customer_server_insert"));
        assertTrue(contains(requiredServices, "connector.customer_server_update"));
        assertTrue(contains(requiredServices, "connector.customer_server_delete"));
        assertTrue(contains(requiredServices, "get_supported_servers_with_properties"));
        assertTrue(contains(requiredServices, "get_customer_servers"));
        assertTrue(contains(requiredServices, "get_server_strategies"));
        assertTrue(contains(requiredServices, "security.access_control.api_key_create"));
        assertTrue(contains(requiredServices, "security.access_control.api_key_delete"));
        assertTrue(contains(requiredServices, "security.access_control.api_key_list_by_principal"));
        assertTrue(contains(requiredServices, "perch.telemetry.start_job"));
        assertTrue(contains(requiredConfig, "EA_EVENT_MANAGER_SERVICE_API_KEY"));
        assertTrue(contains(requiredConfig, "EA_PERCH_RUNTIME_ENV"));
        assertFalse(contains(requiredConfig, "DB_HOST"));
        assertFalse(contains(requiredConfig, "DB_PORT"));
        assertFalse(contains(requiredConfig, "DB_NAME"));
        assertFalse(contains(requiredConfig, "DB_USER_NAME"));
        assertFalse(contains(requiredConfig, "DB_PASSWORD"));
    }

    @Test
    void aggregateDispatchRoutesRequireAuthentication() throws Exception {
        JsonObject manifest = readPluginManifest();

        assertAuthenticatedDispatchService(serviceByType(manifest, "foundry_event_dispatch"));
        assertAuthenticatedDispatchService(serviceByType(manifest, "foundry_query_dispatch"));
    }

    @Test
    void pluginManifestExposesProjectArtifactBrowsing() throws Exception {
        JsonObject manifest = readPluginManifest();

        assertEquals(
                "com.everyarrow.eventengine.plugins.foundry.processors.FoundryQueryHandler",
                serviceByType(manifest, "get_foundry_project_artifacts")
                        .get("handlerClass").getAsString());
        assertEquals(
                "com.everyarrow.eventengine.plugins.foundry.processors.FoundryQueryHandler",
                serviceByType(manifest, "get_foundry_project_artifact")
                        .get("handlerClass").getAsString());
    }

        @Test
        void bootstrapRegistryExecutesAgainstDeploymentDatabase() throws Exception {
                JsonObject registryRoot = JsonParser.parseString(new String(
                                getClass().getClassLoader()
                                                .getResourceAsStream("META-INF/everyarrow/foundry-plugin/service_registry.json")
                                                .readAllBytes(),
                                java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                JsonArray registry = registryRoot.getAsJsonArray("services");

        for (var element : registry) {
            JsonObject service = element.getAsJsonObject();
            assertEquals("EveryArrow", service.get("database").getAsString());
            assertEquals("connector", service.get("schema").getAsString());
            assertTrue(service.get("serviceType").getAsString().startsWith("connector."));
        }
    }

    @Test
    void connectorHelperRoutesServiceCallsThroughConnectorSchema() {
        RecordingFoundryPostgresHelper helper = new RecordingFoundryPostgresHelper();
        ServiceCall call = new ServiceCall();
        call.setType("get_customer_servers");
        call.setParams(new JsonObject());

        helper.processConnectorService(call);

        assertEquals("connector", helper.schema);
        assertEquals("get_customer_servers", helper.serviceType);

        call.setType("delete_customer_server");
        helper.processCustomerServer(call);

        assertEquals("connector", helper.schema);
        assertEquals("delete_customer_server", helper.serviceType);
    }

    @Test
    void rewritesGeneratedRegistryIntoFoundrySecurityNamespace() throws Exception {
        FoundryEventHandler handler = new FoundryEventHandler(null);
        Method rewriteMethod = FoundryEventHandler.class.getDeclaredMethod(
                "buildActiveRegistryJson",
                String.class,
                String.class);
        rewriteMethod.setAccessible(true);

        String rewrittenJson = (String) rewriteMethod.invoke(
                handler,
                "alpha_project_1a2b3c4d",
                """
                [
                  {
                    "database": "marketing",
                    "schema": "contact",
                    "function": "campaign_select_one",
                    "serviceType": "marketing.contact.campaign_select_one",
                    "httpMethod": "POST",
                    "routePath": "/demo/sales/campaign/one",
                    "description": "Load one campaign by id",
                    "definition": "CREATE OR REPLACE FUNCTION contact.campaign_select_one(p_data json) RETURNS json LANGUAGE plpgsql AS $$ BEGIN RETURN p_data; END; $$;",
                    "jsonType": "json"
                  }
                ]
                """);

        JsonObject rewritten = JsonParser.parseString(rewrittenJson)
                .getAsJsonArray()
                .get(0)
                .getAsJsonObject();

        assertEquals(
                "foundry.alpha_project_1a2b3c4d.marketing.contact.campaign_select_one",
                rewritten.get("serviceType").getAsString());
        assertEquals(
                "/demo/sales/campaign/one",
                rewritten.get("routePath").getAsString());
        assertFalse(rewritten.has("definition"));

        JsonObject monitored = rewritten
                .getAsJsonObject("annotations")
                .getAsJsonObject("monitored");
        assertEquals("foundry", monitored.get("application").getAsString());
        assertEquals("alpha_project_1a2b3c4d", monitored.get("system").getAsString());
        assertEquals("Load one campaign by id", monitored.get("description").getAsString());

        JsonObject call = rewritten
                .getAsJsonObject("annotations")
                .getAsJsonObject("call");
        assertEquals("foundry-plugin", call.get("applicationKey").getAsString());
        assertFalse(call.get("open").getAsBoolean());
    }

    @Test
    void projectNamespaceIsPersistedAndDoesNotDoublePrefixRoutes() throws Exception {
        FoundryEventHandler handler = new FoundryEventHandler(null);
        Method namespaceMethod = FoundryEventHandler.class.getDeclaredMethod(
                "namespaceEndpoints",
                String.class,
                List.class);
        namespaceMethod.setAccessible(true);

        @SuppressWarnings("unchecked")
        List<DbDiscoveredService> namespaced = (List<DbDiscoveredService>) namespaceMethod.invoke(
                handler,
                "test_manual_63174e4f",
                List.of(endpoint(
                        "marketing",
                        "contact",
                        "vayne_search_urls_insert",
                        "marketing.contact.vayne_search_urls_insert",
                        "POST",
                        "/vayne-search-urls-insert",
                        "Insert search URL",
                        "SELECT 1",
                        "json")));

        DbDiscoveredService endpoint = namespaced.get(0);
        assertEquals(
                "foundry.test_manual_63174e4f.marketing.contact.vayne_search_urls_insert",
                endpoint.serviceType());
        assertEquals(
                "/vayne-search-urls-insert",
                endpoint.routePath());

        Method rewriteMethod = FoundryEventHandler.class.getDeclaredMethod(
                "buildActiveRegistryJson",
                String.class,
                String.class);
        rewriteMethod.setAccessible(true);
        Path registryPath = tempDir.resolve("namespaced_registry.json");
        FoundryJsonServiceRegistryWriter.write(registryPath, namespaced);
        String activeJson = (String) rewriteMethod.invoke(
                handler,
                "test_manual_63174e4f",
                Files.readString(registryPath));

        assertEquals(
                endpoint.routePath(),
                JsonParser.parseString(activeJson)
                        .getAsJsonArray()
                        .get(0)
                        .getAsJsonObject()
                        .get("routePath")
                        .getAsString());
    }

    @Test
    void generatedRegistryActivationRequiresAuthenticatedPrincipal() {
        FoundryEventHandler handler = new FoundryEventHandler(new Engine());
        ServiceCall parent = new ServiceCall(new Engine());
        parent.setType("generate_foundry_api");
        parent.setSource(ServiceCallSource.REST);
        JsonObject params = new JsonObject();
        params.addProperty("project_id", "project-1");
        params.addProperty("customer_id", "customer-1");
        parent.setParams(params);
        SecurityContext securityContext = new SecurityContext();
        securityContext.setAuthenticated(false);
        securityContext.setPrincipalId("principal-1");
        securityContext.setCustomerId("customer-1");
        parent.setSecurityContext(securityContext);

        SecurityAccessDeniedException ex = assertThrows(
                SecurityAccessDeniedException.class,
                () -> handler.execute(parent));

        assertEquals(
                "Foundry generated registry activation requires an authenticated principal",
                ex.getMessage());
    }

    @Test
    void activeRegistryPolicyKeepsGeneratedFilesUnderManagedPluginDirectory() {
        Path pluginsRoot = tempDir.resolve("plugins").toAbsolutePath().normalize();
        Path pluginDir = FoundryActiveRegistryPolicy.resolvePluginDirectory(
                pluginsRoot,
                "../customer-one");
        Path registryPath = FoundryActiveRegistryPolicy.resolveRegistryPath(
                pluginDir,
                "service_registry_customer.json");

        assertTrue(pluginDir.startsWith(pluginsRoot));
        assertTrue(registryPath.startsWith(pluginDir));
        assertEquals("foundry-generated-customer-one", pluginDir.getFileName().toString());
        assertEquals("service_registry_customer.json", registryPath.getFileName().toString());
    }

    @Test
    void activeRegistryPolicyRejectsNonRegistryFileNames() {
        Path pluginDir = tempDir.resolve("plugins").resolve("foundry-generated-project");

        assertThrows(SecurityAccessDeniedException.class,
                () -> FoundryActiveRegistryPolicy.resolveRegistryPath(pluginDir, "../../plugin.json"));
    }

    @Test
    void authenticatedRequestScopeOverridesUnwrappedDispatchParams() {
        JsonObject outer = new JsonObject();
        outer.addProperty("customer_id", "customer-1");
        JsonObject security = new JsonObject();
        security.addProperty("customer_id", "customer-1");
        security.addProperty("principal_id", "principal-1");
        outer.add("_security", security);

        JsonObject inner = new JsonObject();
        inner.addProperty("project_id", "project-1");

        JsonObject scoped = FoundryRequestScope.from(outer).applyTo(inner);

        assertEquals("customer-1", scoped.get("customer_id").getAsString());
        assertEquals("principal-1", scoped.get("principal_id").getAsString());
        assertEquals("customer-1", scoped.getAsJsonObject("_security").get("customer_id").getAsString());
    }

    @Test
    void authenticatedRequestScopeRejectsMismatchedCustomerId() {
        JsonObject outer = new JsonObject();
        JsonObject security = new JsonObject();
        security.addProperty("customer_id", "customer-1");
        outer.add("_security", security);

        JsonObject inner = new JsonObject();
        inner.addProperty("customer_id", "customer-2");

        SecurityAccessDeniedException ex = assertThrows(
                SecurityAccessDeniedException.class,
                () -> FoundryRequestScope.from(outer).applyTo(inner));

        assertEquals("Request customer_id does not match authenticated customer scope", ex.getMessage());
    }

    @Test
    void queryDispatchRejectsArbitraryDottedServiceType() {
        FoundryQueryHandler handler = new FoundryQueryHandler(new Engine());
        ServiceCall parent = foundryDispatchCall("foundry_query_dispatch", "security.access_control.api_key_list_by_principal");

        SecurityAccessDeniedException ex = assertThrows(
                SecurityAccessDeniedException.class,
                () -> handler.execute(parent));

        assertEquals(
                "Foundry query dispatch type is not allowed: security.access_control.api_key_list_by_principal",
                ex.getMessage());
    }

    @Test
    void eventDispatchRejectsArbitraryDottedServiceType() {
        FoundryEventHandler handler = new FoundryEventHandler(new Engine());
        ServiceCall parent = foundryDispatchCall("foundry_event_dispatch", "security.access_control.api_key_delete");

        SecurityAccessDeniedException ex = assertThrows(
                SecurityAccessDeniedException.class,
                () -> handler.execute(parent));

        assertEquals(
                "Foundry event dispatch type is not allowed: security.access_control.api_key_delete",
                ex.getMessage());
    }

    @Test
    void authenticatedRequestScopeCarriesBearerHintsIntoInnerParams() {
        JsonObject outer = new JsonObject();
        outer.addProperty("auth_provider_id", "auth-1");
        outer.addProperty("email", "dev@everyarrow.com");

        JsonObject inner = new JsonObject();
        inner.addProperty("project_id", "project-1");

        JsonObject scoped = FoundryRequestScope.from(outer).applyTo(inner);

        assertEquals("auth-1", scoped.get("auth_provider_id").getAsString());
        assertEquals("dev@everyarrow.com", scoped.get("email").getAsString());
        assertEquals("auth-1", scoped.getAsJsonObject("_security").get("auth_provider_id").getAsString());
    }

    private ServiceCall foundryDispatchCall(String serviceType, String innerType) {
        ServiceCall parent = new ServiceCall(new Engine());
        parent.setType(serviceType);
        parent.setSource(ServiceCallSource.REST);
        SecurityContext securityContext = new SecurityContext();
        securityContext.setAuthenticated(true);
        securityContext.setPrincipalId("principal-1");
        securityContext.setCustomerId("customer-1");
        parent.setSecurityContext(securityContext);

        JsonObject envelope = new JsonObject();
        envelope.addProperty("type", innerType);
        envelope.add("params", new JsonObject());
        parent.setParams(envelope);
        return parent;
    }

    @Test
    void childServiceCallsCopyParentSourceMetadataAndSecurityContext() {
        TestProcessor processor = new TestProcessor();
        ServiceCall parent = new ServiceCall();
        parent.setType("foundry_event_dispatch");
        parent.setSource(ServiceCallSource.REST);
        parent.putMetadata("http.authorization", "Bearer parent-token");
        SecurityContext securityContext = new SecurityContext();
        securityContext.setAuthenticated(true);
        securityContext.setPrincipalId("principal-1");
        securityContext.addRole("foundry-user");
        parent.setSecurityContext(securityContext);

        ServiceCall child = processor.child(parent);

        assertEquals(ServiceCallSource.REST, child.getSource());
        assertEquals("Bearer parent-token", child.getMetadata("http.authorization"));
        assertNotNull(child.getSecurityContext());
        assertFalse(child.getSecurityContext() == parent.getSecurityContext());
        assertEquals("principal-1", child.getSecurityContext().getPrincipalId());
        assertTrue(child.getSecurityContext().getRoles().contains("foundry-user"));
    }

    @Test
    void connectionPolicyBlocksLocalAndMetadataTargets() {
        JsonObject server = new JsonObject();
        JsonObject details = new JsonObject();
        details.addProperty("host", "169.254.169.254");
        server.add("connectionDetails", details);

        assertThrows(IllegalArgumentException.class, () -> FoundryConnectionPolicy.validateServerJson(server));
        assertThrows(IllegalArgumentException.class, () -> FoundryConnectionPolicy.validateHost("localhost"));
        assertThrows(IllegalArgumentException.class, () -> FoundryConnectionPolicy.validateHost("2130706433"));
        assertThrows(IllegalArgumentException.class, () -> FoundryConnectionPolicy.validateHost("0x7f.0.0.1"));
        assertThrows(IllegalArgumentException.class,
                () -> FoundryConnectionPolicy.validateHost("jdbc:postgresql://127.0.0.1:5432/app"));
        assertThrows(IllegalArgumentException.class,
                () -> FoundryConnectionPolicy.validateHost("jdbc:sqlserver://169.254.169.254:1433;databaseName=app"));
        assertThrows(IllegalArgumentException.class,
                () -> FoundryConnectionPolicy.validateHost("https://metadata.google.internal/computeMetadata/v1"));
        FoundryConnectionPolicy.validateHost("db.example.com");
    }

    @Test
    void apiKeyPolicyAlwaysUsesServerSideFoundryConsoleId() {
        JsonObject requested = new JsonObject();
        requested.addProperty("name", "Generated API key");
        requested.addProperty("key", "client-generated-key");
        requested.addProperty("console_id", "attacker-controlled-console");

        JsonObject scoped = FoundryApiKeyPolicy.buildCreateParams(requested, "foundry-console");

        assertEquals("foundry-console", scoped.get("console_id").getAsString());
        assertFalse(scoped.has("key"));
        assertEquals("attacker-controlled-console", requested.get("console_id").getAsString());
    }

    @Test
    void sqlGeneratorRejectsUnsafeIdentifiers() {
        assertThrows(IllegalArgumentException.class,
                () -> FoundrySqlFunctionGenerator.validateIdentifier("contact;drop schema public", "table"));
        assertThrows(IllegalArgumentException.class,
                () -> FoundrySqlFunctionGenerator.validateIdentifier("contact-name", "table"));
        FoundrySqlFunctionGenerator.validateIdentifier("contact_name", "table");
    }

    @Test
    void generatedViewSelectQuotesQualifiedDisplayColumnNames() throws Exception {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("JobCandidateID", "Emp.StartDate"),
                List.of(),
                Map.of("JobCandidateID", "integer", "Emp.StartDate", "timestamp"),
                Map.of());

        validateTableMetadata(metadata, "vjobcandidateemployment", true);
        String sql = generateSelectAll(metadata, "humanresources", "vjobcandidateemployment");

        assertTrue(sql.contains("SELECT source_row.\"JobCandidateID\", source_row.\"Emp.StartDate\""));
        assertTrue(sql.contains("FROM \"humanresources\".\"vjobcandidateemployment\" AS source_row"));
        assertTrue(sql.contains("(params->>'filter.Emp.StartDate')"));
    }

    @Test
    void generatedTableFunctionsQuoteReservedColumnNames() throws Exception {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("productid", "primary"),
                List.of("productid"),
                Map.of("productid", "int4", "primary", "boolean"),
                Map.of());

        String updateSql = generateUpdate(metadata, "productproductphoto");
        String selectSql = generateSelectAll(metadata, "production", "productproductphoto");

        assertTrue(updateSql.contains("SET \"primary\" = CASE WHEN patch.changes ? 'primary'"));
        assertTrue(updateSql.contains("jsonb_populate_record(NULL::\"productproductphoto\", supplied.value::jsonb)"));
        assertTrue(updateSql.contains("target.\"productid\" = (patch.row_data).\"productid\""));
        assertTrue(selectSql.contains("SELECT source_row.\"productid\", source_row.\"primary\""));
        assertTrue(selectSql.contains("FROM \"production\".\"productproductphoto\" AS source_row"));
    }

    @Test
    void generatedUpdateListAppliesOnlySuppliedFieldsToDistinctPrimaryKeys() {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("id", "decision", "reviewed_at", "generated_summary"),
                List.of("id"),
                Map.of(
                        "id", "int4",
                        "decision", "text",
                        "reviewed_at", "timestamptz",
                        "generated_summary", "text"),
                Map.of(
                        "id", new MetadataUtils.ColumnMetadata("id", "int4", "nextval('job_id_seq'::regclass)", false, true),
                        "decision", new MetadataUtils.ColumnMetadata("decision", "text", null, false, false),
                        "reviewed_at", new MetadataUtils.ColumnMetadata("reviewed_at", "timestamptz", null, false, false),
                        "generated_summary", new MetadataUtils.ColumnMetadata("generated_summary", "text", null, true, false)));

        String sql = FoundrySqlFunctionGenerator.generateUpdateList(metadata, "job");

        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION \"job_update_list\"(p_data JSON)"));
        assertTrue(sql.contains("jsonb_populate_record(NULL::\"job\", v_changes)"));
        assertTrue(sql.contains("\"decision\" = CASE WHEN patch.changes ? 'decision'"));
        assertTrue(sql.contains("ELSE target.\"decision\" END"));
        assertTrue(sql.contains("Duplicate keys are not allowed"));
        assertTrue(sql.contains("'unmatchedKeys'"));
        assertFalse(sql.contains("generated_summary = CASE"));
        assertFalse(sql.contains("'generated_summary'"));
    }

    @Test
    void generatedUpdateListRejectsUnboundedAndMalformedInputs() {
        MetadataUtils.TableMetadata metadata = new MetadataUtils.TableMetadata(
                List.of("id", "decision"),
                List.of("id"),
                Map.of("id", "uuid", "decision", "text"),
                Map.of());

        String sql = FoundrySqlFunctionGenerator.generateUpdateList(metadata, "job");

        assertTrue(sql.contains("ids must be an array"));
        assertTrue(sql.contains("Expected 1 to 10000 keys"));
        assertTrue(sql.contains("changes must contain at least one field"));
        assertTrue(sql.contains("changes contains an unsupported field"));
        assertTrue(sql.contains("WHERE target.\"id\" = (requested.row_data).\"id\""));
    }

    @Test
    void generatedUpsertRejectsTablesWithDatabaseOwnedPrimaryKeys() throws Exception {
        var failure = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> generateUpsert(new MetadataUtils.TableMetadata(
                List.of("id", "name", "created_at"),
                List.of("id"),
                Map.of(
                        "id", "integer",
                        "name", "text",
                        "created_at", "timestamptz"),
                Map.of(
                        "id", new MetadataUtils.ColumnMetadata(
                                "id",
                                "integer",
                                "nextval('campaign_id_seq'::regclass)",
                                false,
                                false),
                        "name", new MetadataUtils.ColumnMetadata(
                                "name",
                                "text",
                                null,
                                false,
                                false),
                        "created_at", new MetadataUtils.ColumnMetadata(
                                "created_at",
                                "timestamptz",
                                "now()",
                                false,
                                false))),
                "campaign"));

        assertTrue(failure.getCause() instanceof IllegalArgumentException);
        assertTrue(failure.getCause().getMessage().contains("Upsert requires"));
    }

    @Test
    void generatedUpsertExcludesDatabaseOwnedNonKeyColumns() throws Exception {
        String sql = generateUpsert(new MetadataUtils.TableMetadata(
                List.of("id", "name", "created_at", "search_vector"),
                List.of("id"),
                Map.of(
                        "id", "uuid",
                        "name", "text",
                        "created_at", "timestamptz",
                        "search_vector", "tsvector"),
                Map.of(
                        "id", new MetadataUtils.ColumnMetadata(
                                "id",
                                "uuid",
                                null,
                                false,
                                false),
                        "name", new MetadataUtils.ColumnMetadata(
                                "name",
                                "text",
                                null,
                                false,
                                false),
                        "created_at", new MetadataUtils.ColumnMetadata(
                                "created_at",
                                "timestamptz",
                                "now()",
                                false,
                                false),
                        "search_vector", new MetadataUtils.ColumnMetadata(
                                "search_vector",
                                "tsvector",
                                null,
                                true,
                                false))),
                "campaign");

        assertTrue(sql.contains("MERGE INTO \"campaign\" AS target"));
        assertTrue(sql.contains("WHEN NOT MATCHED THEN INSERT (\"id\", \"name\", \"created_at\")"));
        assertTrue(sql.contains("ELSE target.\"name\" END"));
        assertTrue(sql.contains("CASE WHEN incoming.changes ? 'created_at'"));
        assertTrue(sql.contains("ELSE (now())::timestamptz END"));
        assertFalse(sql.contains("search_vector"));
    }

        @Test
        void updateTemplateUsesSoftDeleteWhenIsValidExists() {
                Map<String, String> substitutions = UpdateTemplateParameterGenerator.generateSubstitutions(
                                "campaign",
                                List.of("id", "name", "isValid"),
                                "id",
                                Map.of("id", "uuid", "name", "text", "isValid", "boolean"));

                assertTrue(substitutions.get("UPDATE_STATEMENT").contains("SET \"isValid\" = false"));
                assertTrue(substitutions.get("INSERT_STATEMENT").contains("INSERT INTO \"campaign\""));
                assertEquals("Record soft-deleted and new record inserted successfully",
                                substitutions.get("SUCCESS_MESSAGE"));
        }

        @Test
        void updateTemplateDirectlyUpdatesTablesWithoutIsValid() {
                Map<String, String> substitutions = UpdateTemplateParameterGenerator.generateSubstitutions(
                                "campaign",
                                List.of("id", "name"),
                                "id",
                                Map.of("id", "uuid", "name", "text"));

                assertTrue(substitutions.get("UPDATE_STATEMENT").contains("SET \"name\" = x.\"name\""));
                assertEquals("", substitutions.get("INSERT_STATEMENT"));
                assertEquals("Record updated successfully", substitutions.get("SUCCESS_MESSAGE"));
                assertFalse(substitutions.get("UPDATE_STATEMENT").contains("isValid"));
        }

        @Test
        void deleteTemplateUsesSoftDeleteWhenIsValidExists() {
                Map<String, String> substitutions = DeleteTemplateParameterGenerator.generateSubstitutions(
                                "campaign",
                                List.of("id", "name", "isValid"),
                                "id",
                                Map.of("id", "uuid", "name", "text", "isValid", "boolean"));

                assertTrue(substitutions.get("DELETE_STATEMENT").contains("UPDATE \"campaign\""));
                assertTrue(substitutions.get("DELETE_STATEMENT").contains("SET \"isValid\" = false"));
                assertEquals("Record soft-deleted successfully", substitutions.get("SUCCESS_MESSAGE"));
        }

        @Test
        void deleteTemplateHardDeletesTablesWithoutIsValid() {
                Map<String, String> substitutions = DeleteTemplateParameterGenerator.generateSubstitutions(
                                "campaign",
                                List.of("id", "name"),
                                "id",
                                Map.of("id", "uuid", "name", "text"));

                assertTrue(substitutions.get("DELETE_STATEMENT").contains("DELETE FROM \"campaign\""));
                assertFalse(substitutions.get("DELETE_STATEMENT").contains("isValid"));
                assertEquals("Record deleted successfully", substitutions.get("SUCCESS_MESSAGE"));
        }

    private static DbDiscoveredService endpoint(String database,
                                                String schema,
                                                String function,
                                                String serviceType,
                                                String httpMethod,
                                                String routePath,
                                                String description,
                                                String definition,
                                                String jsonType) {
        return new DbDiscoveredService(
                database,
                schema,
                function,
                serviceType,
                httpMethod,
                routePath,
                description,
                definition,
                jsonType,
                null);
    }

    private static String generateUpsert(MetadataUtils.TableMetadata metadata, String tableName) throws Exception {
        Method method = FoundrySqlFunctionGenerator.class.getDeclaredMethod(
                "generateUpsert",
                MetadataUtils.TableMetadata.class,
                String.class);
        method.setAccessible(true);
        return (String) method.invoke(null, metadata, tableName);
    }

    private static String generateSelectAll(MetadataUtils.TableMetadata metadata,
                                            String schema,
                                            String tableName) throws Exception {
        Method method = FoundrySqlFunctionGenerator.class.getDeclaredMethod(
                "generateSelectAll",
                MetadataUtils.TableMetadata.class,
                String.class,
                String.class);
        method.setAccessible(true);
        return (String) method.invoke(null, metadata, schema, tableName);
    }

    private static String generateUpdate(MetadataUtils.TableMetadata metadata,
                                         String tableName) throws Exception {
        Method method = FoundrySqlFunctionGenerator.class.getDeclaredMethod(
                "generateUpdate",
                MetadataUtils.TableMetadata.class,
                String.class);
        method.setAccessible(true);
        return (String) method.invoke(null, metadata, tableName);
    }

    private static void validateTableMetadata(MetadataUtils.TableMetadata metadata,
                                              String tableName,
                                              boolean quotedReadOnlyColumns) throws Exception {
        Method method = FoundrySqlFunctionGenerator.class.getDeclaredMethod(
                "validateTableMetadata",
                MetadataUtils.TableMetadata.class,
                String.class,
                boolean.class);
        method.setAccessible(true);
        method.invoke(null, metadata, tableName, quotedReadOnlyColumns);
    }

        private static boolean contains(JsonArray array, String value) {
                for (var element : array) {
                        if (value.equals(element.getAsString())) {
                                return true;
                        }
                }
                return false;
        }

    @Test
    void surfaceDeletionIsRegisteredWithTheFoundryEventHandler() throws Exception {
        var service = serviceByType(readPluginManifest(), "delete_foundry_surface");
        assertEquals("com.everyarrow.eventengine.plugins.foundry.processors.FoundryEventHandler",
                service.get("handlerClass").getAsString());
    }

    private JsonObject readPluginManifest() throws Exception {
        return JsonParser.parseString(new String(
                getClass().getClassLoader()
                        .getResourceAsStream("META-INF/everyarrow/plugin.json")
                        .readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static JsonObject serviceByType(JsonObject manifest, String serviceType) {
        JsonArray services = manifest.getAsJsonArray("services");
        for (var element : services) {
            JsonObject service = element.getAsJsonObject();
            if (serviceType.equals(service.get("serviceType").getAsString())) {
                return service;
            }
        }
        throw new AssertionError("Missing serviceType: " + serviceType);
    }

    private static void assertAuthenticatedDispatchService(JsonObject service) {
        assertNotNull(service);
        JsonObject annotations = service.getAsJsonObject("annotations");
        assertNotNull(annotations);
        assertFalse(annotations.getAsJsonObject("call").get("open").getAsBoolean());
        assertFalse(annotations.getAsJsonObject("secured").get("isPublic").getAsBoolean());
    }

    private static final class RecordingFoundryPostgresHelper extends FoundryPostgresHelper {
        private String serviceType;
        private String schema;

        @Override
        public String process(ServiceCall serviceCall, String schema) {
            this.serviceType = serviceCall.getType();
            this.schema = schema;
            return "{}";
        }
    }

    private static final class TestProcessor extends com.everyarrow.eventengine.plugins.foundry.processors.BaseProcessor {

        private TestProcessor() {
            super(null);
        }

        private ServiceCall child(ServiceCall parent) {
            return newServiceCall(parent, new JsonObject(), "security.access_control.api_key_create");
        }

        @Override
        public JsonElement execute(JsonObject params, String type, String source) {
            return new JsonObject();
        }
    }
}
