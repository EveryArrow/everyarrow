package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.io.NewTargetDefinition;
import com.everyarrow.dittoe.io.NewTargetDefinitionProvider;
import com.everyarrow.dittoe.io.Reader;
import com.everyarrow.dittoe.io.ResourceCatalog;
import com.everyarrow.dittoe.io.ResourceFieldProvider;
import com.everyarrow.dittoe.io.ResourceIdentityProvider;
import com.everyarrow.dittoe.io.ResourcePresentation;
import com.everyarrow.dittoe.io.ResourcePresentationProvider;
import com.everyarrow.dittoe.io.ResourcePropertyDescriptor;
import com.everyarrow.dittoe.io.TargetPropertyDescriptor;
import com.everyarrow.dittoe.io.TargetPropertyInputType;
import com.everyarrow.dittoe.io.WriteStrategy;
import com.everyarrow.dittoe.io.Writer;
import com.everyarrow.dittoe.io.database.servers.jdbc.reader.strategy.SelectStrategy;
import com.everyarrow.dittoe.io.database.servers.jdbc.writer.strategy.InsertStrategy;
import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.everyarrow.dittoe.schema.DataType;
import org.everyarrow.dittoe.schema.Field;
import org.everyarrow.dittoe.schema.Resource;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DittoeResourceDiscoveryServiceTest {
    private static final String CUSTOMER_ID = "10000000-0000-0000-0000-000000000001";
    private static final String PROJECT_ID = "20000000-0000-0000-0000-000000000002";

    @Test
    void discoveryReturnsSafeQualifiedResourcesAndExactCase() throws Exception {
        FakeServer server = FakeServer.source(List.of(
                resource("Orders", orderedMap("schema", "Sales", "password", "never-return")),
                resource("Orders", orderedMap("schema", "sales", "password", "never-return"))));
        FakeRepository repository = repository(SelectStrategy.class, "Select", true);
        DittoeResourceDiscoveryService service = service(repository, server);

        JsonObject response = service.discover(discoveryRequest("SOURCE"));

        assertEquals(
                Set.of("contract_version", "connection", "role", "capabilities", "presentation",
                        "strategy", "target_definition", "resources"),
                response.keySet());
        assertEquals(1, response.get("contract_version").getAsInt());
        assertEquals("SOURCE", response.get("role").getAsString());
        assertEquals("Database", response.getAsJsonObject("connection").get("fads_type").getAsString());
        assertTrue(response.getAsJsonObject("capabilities").get("resource_catalog").getAsBoolean());
        assertFalse(response.getAsJsonObject("capabilities").get("new_target_definition").getAsBoolean());
        assertTrue(response.get("target_definition").isJsonNull());

        JsonArray resources = response.getAsJsonArray("resources");
        assertEquals(2, resources.size());
        assertEquals("Sales", resources.get(0).getAsJsonObject()
                .getAsJsonObject("reference").getAsJsonObject("identity_properties")
                .get("schema").getAsString());
        assertEquals("sales", resources.get(1).getAsJsonObject()
                .getAsJsonObject("reference").getAsJsonObject("identity_properties")
                .get("schema").getAsString());
        assertFalse(resources.get(0).getAsJsonObject().getAsJsonObject("properties").has("password"));
        assertFalse(response.toString().contains("connection-secret"));
        assertFalse(response.toString().contains("redacted-private-key"));
        JsonObject strategy = response.getAsJsonObject("strategy");
        assertEquals(10, strategy.get("default_id").getAsInt());
        assertFalse(strategy.getAsJsonArray("options").get(0).getAsJsonObject().has("path"));
        assertTrue(server.closed);
    }

    @Test
    void targetDiscoveryUsesDefaultWriteStrategyForNewTargetDefinition() throws Exception {
        FakeServer server = FakeServer.target(List.of(resource("Existing", Map.of("schema", "Public"))));
        FakeRepository repository = repository(InsertStrategy.class, "Insert", true);
        repository.expectedRole = DittoeResourceDiscoveryService.Role.TARGET;
        DittoeResourceDiscoveryService service = service(repository, server);

        JsonObject response = service.discover(discoveryRequest("TARGET"));

        assertTrue(response.getAsJsonObject("capabilities").get("new_target_definition").getAsBoolean());
        JsonObject definition = response.getAsJsonObject("target_definition");
        assertEquals("Table", definition.get("resource_name_label").getAsString());
        assertEquals("[a-zA-Z_-]", definition.getAsJsonObject("field_name_rules")
                .get("allowed_character_pattern").getAsString());
        JsonObject property = definition.getAsJsonArray("required_properties").get(0).getAsJsonObject();
        assertEquals("schema", property.get("key").getAsString());
        assertEquals("TEXT", property.get("input_type").getAsString());
        assertTrue(property.get("required").getAsBoolean());
        JsonObject rules = property.getAsJsonObject("name_rules");
        assertEquals(1, rules.get("min_length").getAsInt());
        assertEquals(128, rules.get("max_length").getAsInt());
        assertEquals("abcdefghijklmnopqrstuvwxyz-", rules.get("allowed_characters").getAsString());
        assertFalse(rules.has("pattern"));
        assertEquals(0, ((CountingWriter) server.getWriter()).writeCalls);
        assertTrue(server.closed);
    }

    @Test
    void targetChoicesIncludeContainersWithoutResources() throws Exception {
        FakeServer server = FakeServer.target(List.of());
        server.selectProperty = true;
        FakeRepository repository = repository(InsertStrategy.class, "Insert", true);
        repository.expectedRole = DittoeResourceDiscoveryService.Role.TARGET;
        JsonObject response = service(repository, server).discover(discoveryRequest("TARGET"));
        JsonObject property = response.getAsJsonObject("target_definition")
                .getAsJsonArray("required_properties").get(0).getAsJsonObject();
        assertEquals("SELECT", property.get("input_type").getAsString());
        assertEquals("empty-container", property.getAsJsonArray("options").get(0).getAsString());
        assertEquals(0, response.getAsJsonArray("resources").size());
        assertEquals(0, ((CountingWriter) server.getWriter()).writeCalls);
        assertTrue(server.closed);
    }

    @Test
    void lazyFieldsResolveSameNameByExactQualifiedIdentity() throws Exception {
        FakeServer server = FakeServer.source(List.of(
                resource("Orders", Map.of("schema", "Sales")),
                resource("Orders", Map.of("schema", "sales"))));
        server.fields.put("Sales", List.of(new Field("OrderID", DataType.Integer, false)));
        server.fields.put("sales", List.of(new Field("orderid", DataType.Integer, true)));
        DittoeResourceDiscoveryService service = service(
                repository(SelectStrategy.class, "Select", true), server);

        JsonObject request = fieldsRequest("Orders", Map.of("schema", "sales"));
        JsonObject response = service.fields(request);

        assertEquals("sales", response.getAsJsonObject("resource_reference")
                .getAsJsonObject("identity_properties").get("schema").getAsString());
        JsonObject field = response.getAsJsonArray("fields").get(0).getAsJsonObject();
        assertEquals("orderid", field.get("name").getAsString());
        assertEquals("Integer", field.get("data_type").getAsString());
        assertTrue(field.get("nullable").getAsBoolean());
        assertTrue(server.closed);
    }

    @Test
    void unsupportedCapabilitiesAreAdvertisedAndFieldUseFailsExplicitly() throws Exception {
        BareServer discoveryServer = new BareServer();
        DittoeResourceDiscoveryService discoveryService = service(
                repository(SelectStrategy.class, "Select", true), discoveryServer);

        JsonObject response = discoveryService.discover(discoveryRequest("SOURCE"));

        assertFalse(response.getAsJsonObject("capabilities").get("resource_catalog").getAsBoolean());
        assertFalse(response.getAsJsonObject("capabilities").get("resource_fields").getAsBoolean());
        assertEquals(0, response.getAsJsonArray("resources").size());

        BareServer fieldsServer = new BareServer();
        DittoeDiscoveryException exception = assertThrows(DittoeDiscoveryException.class,
                () -> service(repository(SelectStrategy.class, "Select", true), fieldsServer)
                        .fields(fieldsRequest("Orders", Map.of())));
        assertEquals("UNSUPPORTED_CAPABILITY", exception.code());
        assertTrue(fieldsServer.closed);
    }

    @Test
    void emptyCatalogIsAValidSuccessfulDiscovery() throws Exception {
        FakeServer server = FakeServer.source(List.of());

        JsonObject response = service(repository(SelectStrategy.class, "Select", true), server)
                .discover(discoveryRequest("SOURCE"));

        assertTrue(response.getAsJsonObject("capabilities").get("resource_catalog").getAsBoolean());
        assertEquals(0, response.getAsJsonArray("resources").size());
        assertTrue(server.closed);
    }

    @Test
    void unauthorizedAndMissingConnectionsRemainDistinct() throws Exception {
        FakeRepository unauthorized = repository(SelectStrategy.class, "Select", true);
        unauthorized.scoped = false;
        unauthorized.exists = true;
        DittoeDiscoveryException unauthorizedError = assertThrows(DittoeDiscoveryException.class,
                () -> service(unauthorized, FakeServer.source(List.of()))
                        .discover(discoveryRequest("SOURCE")));
        assertEquals("UNAUTHORIZED_CONNECTION", unauthorizedError.code());

        FakeRepository missing = repository(SelectStrategy.class, "Select", true);
        missing.scoped = false;
        missing.exists = false;
        DittoeDiscoveryException missingError = assertThrows(DittoeDiscoveryException.class,
                () -> service(missing, FakeServer.source(List.of()))
                        .discover(discoveryRequest("SOURCE")));
        assertEquals("CONNECTION_NOT_FOUND", missingError.code());
    }

    @Test
    void rejectsExecutableOrUnknownClientProperties() throws Exception {
        JsonObject request = discoveryRequest("SOURCE");
        request.addProperty("strategy_path", InsertStrategy.class.getName());

        DittoeDiscoveryException exception = assertThrows(DittoeDiscoveryException.class,
                () -> service(repository(SelectStrategy.class, "Select", true),
                        FakeServer.source(List.of())).discover(request));

        assertEquals("INVALID_REQUEST", exception.code());
    }

    @Test
    void invalidRoleResourceNotFoundAndConnectorFailureRemainDistinct() throws Exception {
        DittoeDiscoveryException invalidRole = assertThrows(DittoeDiscoveryException.class,
                () -> service(repository(SelectStrategy.class, "Select", true),
                        FakeServer.source(List.of())).discover(discoveryRequest("source")));
        assertEquals("INVALID_STRATEGY_ROLE", invalidRole.code());

        DittoeDiscoveryException notFound = assertThrows(DittoeDiscoveryException.class,
                () -> service(repository(SelectStrategy.class, "Select", true),
                        FakeServer.source(List.of(resource("Orders", Map.of("schema", "Sales")))))
                        .fields(fieldsRequest("Customers", Map.of("schema", "Sales"))));
        assertEquals("RESOURCE_NOT_FOUND", notFound.code());

        FakeServer failingServer = FakeServer.source(List.of());
        failingServer.failCatalog = true;
        DittoeDiscoveryException discoveryFailure = assertThrows(DittoeDiscoveryException.class,
                () -> service(repository(SelectStrategy.class, "Select", true), failingServer)
                        .discover(discoveryRequest("SOURCE")));
        assertEquals("DISCOVERY_FAILED", discoveryFailure.code());
        assertTrue(failingServer.closed);
    }

    @Test
    void strategyRegistryConfigurationFailuresAreNotMaskedAsUnsupported() throws Exception {
        assertStrategyFailure(List.of(), "STRATEGY_DEFAULT_MISSING");
        assertStrategyFailure(List.of(
                strategy(10, "Select A", SelectStrategy.class.getName(), true),
                strategy(11, "Select B", SelectStrategy.class.getName(), true)),
                "STRATEGY_DEFAULT_AMBIGUOUS");
        assertStrategyFailure(List.of(strategy(10, "Missing", "not.available.Strategy", true)),
                "STRATEGY_CLASS_UNAVAILABLE");
        assertStrategyFailure(List.of(strategy(10, "Wrong role", InsertStrategy.class.getName(), true)),
                "STRATEGY_ROLE_MISMATCH");
    }

    @Test
    void invalidIdentityShapeAndAmbiguousQualifiedIdentityAreDistinct() throws Exception {
        FakeServer invalidShapeServer = FakeServer.source(List.of(
                resource("Orders", Map.of("schema", "Sales"))));
        DittoeDiscoveryException invalid = assertThrows(DittoeDiscoveryException.class,
                () -> service(repository(SelectStrategy.class, "Select", true), invalidShapeServer)
                        .fields(fieldsRequest("Orders", Map.of())));
        assertEquals("INVALID_RESOURCE_REFERENCE", invalid.code());

        FakeServer ambiguousServer = FakeServer.source(List.of(
                resource("Orders", Map.of("schema", "Sales")),
                resource("Orders", Map.of("schema", "Sales"))));
        DittoeDiscoveryException ambiguous = assertThrows(DittoeDiscoveryException.class,
                () -> service(repository(SelectStrategy.class, "Select", true), ambiguousServer)
                        .fields(fieldsRequest("Orders", Map.of("schema", "Sales"))));
        assertEquals("AMBIGUOUS_RESOURCE_IDENTITY", ambiguous.code());
    }

    @Test
    void fourFadsFixtureIsRedactedTransportShapeOnly() {
        try (InputStreamReader reader = new InputStreamReader(
                getClass().getResourceAsStream("/dittoe-resource-discovery-four-fads-v1.json"),
                StandardCharsets.UTF_8)) {
            JsonObject fixture = JsonParser.parseReader(reader).getAsJsonObject();

            assertEquals("transport_shape_only", fixture.get("evidence").getAsString());
            JsonArray families = fixture.getAsJsonArray("fads_families");
            assertEquals(4, families.size());
            List<String> fadsTypes = new ArrayList<>();
            for (var family : families) {
                fadsTypes.add(family.getAsJsonObject().getAsJsonObject("connection")
                        .get("fads_type").getAsString());
            }
            assertEquals(List.of("File", "API", "Database", "Stream"), fadsTypes);
            for (var family : families) {
                JsonObject example = family.getAsJsonObject();
                assertEquals(Set.of("contract_version", "connection", "role", "capabilities",
                        "presentation", "strategy", "target_definition", "resources"), example.keySet());
                assertEquals(0, example.getAsJsonArray("resources").size());
                assertFalse(example.toString().toLowerCase().contains("password"));
                assertFalse(example.toString().contains("com.everyarrow"));
            }
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private static void assertStrategyFailure(
            List<DittoeDiscoveryRepository.RegisteredStrategy> strategies,
            String code) throws Exception {
        FakeRepository repository = repository(SelectStrategy.class, "Select", true);
        repository.strategies = new ArrayList<>(strategies);

        DittoeDiscoveryException exception = assertThrows(DittoeDiscoveryException.class,
                () -> service(repository, FakeServer.source(List.of()))
                        .discover(discoveryRequest("SOURCE")));

        assertEquals(code, exception.code());
        assertFalse(exception.getMessage().contains("not.available"));
    }

    @Test
    void directFieldLookupSkipsCatalogAndStillRequiresScope() throws Exception {
        DirectFieldServer server = new DirectFieldServer();
        JsonObject result = service(repository(SelectStrategy.class, "Select", true), server)
                .fields(fieldsRequest("Orders", Map.of("schema", "Sales")));
        assertEquals("id", result.getAsJsonArray("fields").get(0).getAsJsonObject().get("name").getAsString());
        assertEquals(1, server.lookups);
        FakeRepository denied = repository(SelectStrategy.class, "Select", true);
        denied.scoped = false;
        assertEquals("UNAUTHORIZED_CONNECTION", assertThrows(DittoeDiscoveryException.class,
                () -> service(denied, server).fields(fieldsRequest("Orders", Map.of("schema", "Sales")))).code());
        assertEquals(1, server.lookups);
    }

    private static final class DirectFieldServer extends FakeServer
            implements com.everyarrow.dittoe.io.QualifiedResourceFieldProvider {
        private int lookups;
        DirectFieldServer() throws ExecutionException { super(new Reader() { }, null, List.of()); }
        @Override public List<Resource> getResources() { throw new AssertionError("Direct lookup must not list catalog"); }
        @Override public Map<String, List<Field>> getResourcesFields(List<Resource> resources) {
            throw new AssertionError("Direct lookup must not fetch fields twice");
        }
        @Override public Optional<List<Field>> getResourceFields(com.everyarrow.dittoe.io.QualifiedResourceIdentity identity) {
            assertEquals("Orders", identity.resourceName());
            assertEquals(Map.of("schema", "Sales"), identity.identityProperties());
            lookups++;
            return Optional.of(List.of(new Field("id", DataType.Integer, false)));
        }
    }

    private static DittoeResourceDiscoveryService service(
            FakeRepository repository,
            IOServer server) {
        return new DittoeResourceDiscoveryService(
                repository,
                (connection, role) -> server,
                DittoeResourceDiscoveryServiceTest.class.getClassLoader());
    }

    private static FakeRepository repository(
            Class<?> strategyClass,
            String strategyName,
            boolean defaultStrategy) {
        FakeRepository repository = new FakeRepository();
        repository.strategies.add(strategy(10, strategyName, strategyClass.getName(), defaultStrategy));
        return repository;
    }

    private static DittoeDiscoveryRepository.RegisteredStrategy strategy(
            int id,
            String name,
            String classPath,
            boolean defaultStrategy) {
        return new DittoeDiscoveryRepository.RegisteredStrategy(id, name, classPath, defaultStrategy);
    }

    private static JsonObject discoveryRequest(String role) {
        JsonObject request = scopedRequest(role);
        request.addProperty("customer_server_id", 900001);
        return request;
    }

    private static JsonObject fieldsRequest(String resourceName, Map<String, String> identity) {
        JsonObject request = scopedRequest("SOURCE");
        JsonObject reference = new JsonObject();
        reference.addProperty("customer_server_id", 900001);
        reference.addProperty("resource_name", resourceName);
        JsonObject identityJson = new JsonObject();
        identity.forEach(identityJson::addProperty);
        reference.add("identity_properties", identityJson);
        request.add("resource_reference", reference);
        return request;
    }

    private static JsonObject scopedRequest(String role) {
        JsonObject request = new JsonObject();
        request.addProperty("contract_version", 1);
        request.addProperty("customer_id", CUSTOMER_ID);
        request.addProperty("project_id", PROJECT_ID);
        request.addProperty("role", role);
        return request;
    }

    private static Resource resource(String name, Map<String, String> properties) {
        Resource resource = new Resource();
        resource.setResourceName(name);
        resource.setResourceProperties(new LinkedHashMap<>(properties));
        return resource;
    }

    private static Map<String, String> orderedMap(String... entries) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            result.put(entries[index], entries[index + 1]);
        }
        return result;
    }

    private static final class FakeRepository implements DittoeDiscoveryRepository {
        private final SavedConnection connection = new SavedConnection(
                900001, 22, "Warehouse", "Database", "PostgreSQL", protectedProperties());
        private List<RegisteredStrategy> strategies = new ArrayList<>();
        private boolean scoped = true;
        private boolean exists = true;
        private DittoeResourceDiscoveryService.Role expectedRole =
                DittoeResourceDiscoveryService.Role.SOURCE;

        @Override
        public Optional<SavedConnection> findScopedConnection(
                String customerId,
                String projectId,
                int customerServerId) {
            assertEquals(CUSTOMER_ID, customerId);
            assertEquals(PROJECT_ID, projectId);
            assertEquals(900001, customerServerId);
            return scoped ? Optional.of(connection) : Optional.empty();
        }

        @Override
        public boolean connectionExists(int customerServerId) {
            return exists;
        }

        @Override
        public List<RegisteredStrategy> findStrategies(
                int supportedServerId,
                DittoeResourceDiscoveryService.Role role) {
            assertEquals(22, supportedServerId);
            assertEquals(expectedRole, role);
            return List.copyOf(strategies);
        }

        private static JsonObject protectedProperties() {
            JsonObject properties = new JsonObject();
            properties.addProperty("password", "connection-secret");
            properties.addProperty("private_key", "redacted-private-key");
            return properties;
        }
    }

    private static class FakeServer extends IOServer implements
            ResourceCatalog,
            ResourceFieldProvider,
            ResourceIdentityProvider,
            ResourcePresentationProvider,
            NewTargetDefinitionProvider {
        private final List<Resource> resources;
        private final Map<String, List<Field>> fields = new LinkedHashMap<>();
        private boolean closed;
        private boolean failCatalog;
        private boolean selectProperty;

        private FakeServer(Reader reader, Writer writer, List<Resource> resources) throws ExecutionException {
            super(reader, writer);
            this.resources = resources;
        }

        static FakeServer source(List<Resource> resources) throws ExecutionException {
            return new FakeServer(new Reader() { }, null, resources);
        }

        static FakeServer target(List<Resource> resources) throws ExecutionException {
            return new FakeServer(null, new CountingWriter(), resources);
        }

        @Override
        public List<Resource> getResources() {
            if (failCatalog) {
                throw new IllegalStateException("simulated connector failure");
            }
            return resources;
        }

        @Override
        public Map<String, List<Field>> getResourcesFields(List<Resource> requestedResources) {
            Resource requested = requestedResources.getFirst();
            String schema = requested.getResourceProperties().get("schema");
            return Map.of(requested.getResourceName(), fields.getOrDefault(schema, List.of()));
        }

        @Override
        public List<String> resourceIdentityPropertyKeys() {
            return List.of("schema");
        }

        @Override
        public ResourcePresentation getResourcePresentation() {
            return new ResourcePresentation("Table", List.of(
                    new ResourcePropertyDescriptor("schema", "Schema", true)));
        }

        @Override
        public Optional<NewTargetDefinition> describeNewTargetDefinition(
                Class<? extends WriteStrategy> writeStrategyType) {
            if (writeStrategyType != InsertStrategy.class) {
                return Optional.empty();
            }
            return Optional.of(new NewTargetDefinition("Table", List.of(
                    new TargetPropertyDescriptor(
                            "schema", "Schema", selectProperty ? TargetPropertyInputType.SELECT : TargetPropertyInputType.TEXT, true,
                            new com.everyarrow.dittoe.io.ObjectNameRules(1, 128,
                                    "abcdefghijklmnopqrstuvwxyz-", "Use lowercase letters or hyphens."))), null, null,
                    new com.everyarrow.dittoe.io.FieldNameRules("[a-zA-Z_-]")));
        }

        @Override
        public List<String> discoverTargetPropertyOptions(String propertyKey) {
            assertEquals("schema", propertyKey);
            return List.of("empty-container");
        }

        @Override
        public void testConnection() {
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static final class CountingWriter extends Writer {
        private int writeCalls;

        private CountingWriter() throws ExecutionException {
        }

        @Override
        public void write() {
            writeCalls++;
        }
    }

    private static final class BareServer extends IOServer {
        private boolean closed;

        private BareServer() throws ExecutionException {
            super(new Reader() { }, null);
        }

        @Override
        public void testConnection() {
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
