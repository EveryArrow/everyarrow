package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.io.MergePropertyProvider;
import com.everyarrow.dittoe.io.NewTargetDefinition;
import com.everyarrow.dittoe.io.NewTargetDefinitionProvider;
import com.everyarrow.dittoe.io.Reader;
import com.everyarrow.dittoe.io.ResourceCatalog;
import com.everyarrow.dittoe.io.ResourceFieldProvider;
import com.everyarrow.dittoe.io.ResourceIdentityProvider;
import com.everyarrow.dittoe.io.TargetPropertyDescriptor;
import com.everyarrow.dittoe.io.TargetPropertyInputType;
import com.everyarrow.dittoe.io.WriteStrategy;
import com.everyarrow.dittoe.io.Writer;
import com.everyarrow.dittoe.io.database.servers.jdbc.reader.strategy.SelectStrategy;
import com.everyarrow.dittoe.io.database.servers.jdbc.writer.strategy.InsertStrategy;
import com.everyarrow.dittoe.io.database.servers.mssql.writer.strategy.MergeStrategy;
import com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.UpsertOnConflictStrategy;
import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.everyarrow.dittoe.schema.DataType;
import org.everyarrow.dittoe.schema.Field;
import org.everyarrow.dittoe.schema.Resource;
import org.everyarrow.dittoe.schema.ServerType;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WizardDraftPreparationServiceTest {
    private static final String CUSTOMER_ID = "10000000-0000-0000-0000-000000000001";
    private static final String PROJECT_ID = "20000000-0000-0000-0000-000000000002";
    private static final String PERCH_ENVIRONMENT = "Development";
    private static final int SOURCE_ID = 900001;
    private static final int TARGET_ID = 900002;

    @Test
    void rejectsInvalidExplicitTargetCharactersBeforePersistenceAndPreservesSourceName() throws Exception {
        FakeServer source = FakeServer.source();
        source.includeDotted = true;
        FakeServer target = FakeServer.target(true);
        target.fieldNameRules = new com.everyarrow.dittoe.io.FieldNameRules("[a-zA-Z_-]");
        Fixture fixture = new Fixture(new DittoeResourceDiscoveryService(new FakeRepository(InsertStrategy.class),
                (connection, role) -> role == DittoeResourceDiscoveryService.Role.SOURCE ? source : target,
                getClass().getClassLoader()));
        JsonObject invalid = draft(explicitSelection("Emp.StartDate"), mappings(Map.entry("Emp.StartDate", "Emp.StartDate")),
                definition(Map.of("schema", "reporting")));
        assertThrows(DittoeDiscoveryException.class, () -> fixture.service().prepare(invalid, CUSTOMER_ID));
        assertTrue(fixture.protectedPipeline == null);
        JsonObject valid = draft(explicitSelection("Emp.StartDate"), mappings(Map.entry("Emp.StartDate", "Emp-StartDate")),
                definition(Map.of("schema", "reporting")));
        fixture.service().prepare(valid, CUSTOMER_ID);
        JsonObject mapping = fixture.protectedPipeline.getAsJsonArray("S2TMap").get(0).getAsJsonObject();
        assertEquals("Emp.StartDate", mapping.getAsJsonObject("sourceField").get("name").getAsString());
        assertEquals("Emp-StartDate", mapping.getAsJsonObject("targetField").get("name").getAsString());
    }

    @Test
    void discoversCatalogOnceAndReportsCompletedEntriesAcrossTheDraft() throws Exception {
        FakeServer source = FakeServer.source();
        FakeServer target = FakeServer.target(true);
        Fixture fixture = new Fixture(new DittoeResourceDiscoveryService(new FakeRepository(InsertStrategy.class),
                (connection, role) -> role == DittoeResourceDiscoveryService.Role.SOURCE ? source : target,
                getClass().getClassLoader()));
        JsonObject request = draft(explicitSelection("OrderID"), mappings(Map.entry("OrderID", "OrderID")),
                definition(Map.of("schema", "reporting")));
        JsonObject second = request.getAsJsonArray("pipelines").get(0).getAsJsonObject().deepCopy();
        second.addProperty("client_entry_id", java.util.UUID.randomUUID().toString());
        second.addProperty("pipeline_name", "Second pipeline");
        second.getAsJsonObject("target").getAsJsonObject("definition").addProperty("resource_name", "SecondOrders");
        request.getAsJsonArray("pipelines").add(second);
        List<Integer> progress = new ArrayList<>();
        fixture.service().prepare(request, CUSTOMER_ID, progress::add);
        assertEquals(List.of(1, 2), progress);
        assertEquals(1, source.catalogReads);
        assertEquals(0, target.catalogReads);
    }

    @Test
    void preparesQualifiedExplicitSelectionAndRenameWithoutUnsupportedMetadataAtPersistenceBoundary()
            throws Exception {
        Fixture fixture = fixture(true);
        JsonObject fixtureJson = loadFixture();
        assertEquals("backend_test_fixture", fixtureJson.get("evidence").getAsString());
        JsonObject draft = fixtureJson.getAsJsonObject("wizard_draft");
        ServiceCall call = scopedCreateCall(draft);
        CapturingPostgresHelper persistence = new CapturingPostgresHelper();
        SetupOrchestration setup = new SetupOrchestration(null, persistence, fixture.service());

        setup.prepareForPersistence(call);
        setup.persistPreparedGroup(call);

        JsonObject persisted = persistence.params;
        assertFalse(persisted.has("wizard_draft"));
        assertEquals(SOURCE_ID, persisted.get("source_server_id").getAsInt());
        assertEquals(TARGET_ID, persisted.get("target_server_id").getAsInt());
        JsonObject pmd = persisted.getAsJsonArray("pipeline_metadata_list").get(0).getAsJsonObject();
        JsonObject source = pmd.getAsJsonObject("sourceResourceToProcess");
        assertEquals("sales", source.getAsJsonObject("resourceProperties").get("schema").getAsString());
        assertEquals(2, source.getAsJsonArray("fields").size());
        assertEquals("OrderID", source.getAsJsonArray("fields").get(0).getAsJsonObject().get("name").getAsString());
        JsonObject mapping = pmd.getAsJsonArray("S2TMap").get(0).getAsJsonObject();
        assertEquals("OrderID", mapping.getAsJsonObject("sourceField").get("name").getAsString());
        assertEquals("OrderKey", mapping.getAsJsonObject("targetField").get("name").getAsString());
        assertEquals(SelectStrategy.class.getName(), source.get("strategy").getAsString());
        assertEquals(InsertStrategy.class.getName(),
                pmd.getAsJsonObject("targetResourceToProcess").get("strategy").getAsString());
        assertEquals(pmd, fixture.protectedPipeline);
    }

    @Test
    void targetProjectionPreservesSourceTypeAndAppearsInPreview() throws Exception {
        FakeServer source = FakeServer.source();
        source.includeXml = true;
        FakeServer target = FakeServer.target(true);
        Fixture fixture = new Fixture(new DittoeResourceDiscoveryService(
                new FakeRepository(InsertStrategy.class),
                (connection, role) -> role == DittoeResourceDiscoveryService.Role.SOURCE ? source : target,
                getClass().getClassLoader()));
        JsonObject request = draft(explicitSelection("XmlDocument"),
                mappings(Map.entry("XmlDocument", "DocumentText")), definition(Map.of("schema", "reporting")));
        request.addProperty("customer_id", CUSTOMER_ID);

        JsonObject preview = fixture.service().preview(request);

        JsonObject persistedMapping = fixture.protectedPipeline.getAsJsonArray("S2TMap").get(0).getAsJsonObject();
        assertEquals("XML", persistedMapping.getAsJsonObject("sourceField").get("dataType").getAsString());
        assertEquals("String", persistedMapping.getAsJsonObject("targetField").get("dataType").getAsString());
        JsonObject displayedMapping = preview.getAsJsonArray("pipelines").get(0).getAsJsonObject()
                .getAsJsonArray("field_mappings").get(0).getAsJsonObject();
        assertEquals("XML", displayedMapping.get("source_data_type").getAsString());
        assertEquals("String", displayedMapping.get("target_data_type").getAsString());
    }

    @Test
    void allSelectionPreservesCaseDistinctFieldsAndPreviewIsSafeAndStable() throws Exception {
        Fixture fixture = fixture(true);
        JsonObject draft = draft(allSelection(), mappings(
                Map.entry("OrderID", "OrderID"),
                Map.entry("orderid", "orderid"),
                Map.entry("CustomerName", "CustomerName"),
                Map.entry("CreatedAt", "CreatedAt")), definition(Map.of("schema", "reporting")));
        JsonObject scoped = draft.deepCopy();
        scoped.addProperty("customer_id", CUSTOMER_ID);
        scoped.addProperty("principal_id", "40000000-0000-0000-0000-000000000004");
        scoped.add("_security", new JsonObject());

        JsonObject first = fixture.service().preview(scoped);
        Fixture secondFixture = fixture(true);
        JsonObject second = secondFixture.service().preview(scoped);

        JsonArray selected = first.getAsJsonArray("pipelines").get(0).getAsJsonObject()
                .getAsJsonObject("source").getAsJsonArray("selected_field_names");
        assertEquals(4, selected.size());
        assertEquals("OrderID", selected.get(0).getAsString());
        assertEquals("orderid", selected.get(1).getAsString());
        assertEquals("CustomerName", selected.get(2).getAsString());
        assertEquals("CreatedAt", selected.get(3).getAsString());
        assertEquals(first.get("preparation_fingerprint"), second.get("preparation_fingerprint"));
        assertFalse(first.toString().contains("connection-secret"));
        assertFalse(first.toString().contains("\"connection_details\""));
        assertFalse(first.toString().contains("\"server\":"));
        assertTrue(fixture.protectorCalls > 0);
    }

    @Test
    void rejectsUnknownTargetPropertyBeforeConnectorDerivedProperties() throws Exception {
        Fixture fixture = fixture(true);
        JsonObject definition = definition(Map.of("schema", "reporting", "objectKey", "not-browser-owned"));

        DittoeDiscoveryException error = assertThrows(DittoeDiscoveryException.class,
                () -> fixture.service().prepare(
                        draft(explicitSelection("OrderID"), mappings(Map.entry("OrderID", "OrderID")), definition),
                        CUSTOMER_ID));

        assertEquals("TARGET_PROPERTY_REQUIRED", error.code());
        assertEquals(0, fixture.protectorCalls);
    }

    @Test
    void rejectsUnsupportedNewTargetAndWrongRoleStrategyDistinctly() throws Exception {
        Fixture unsupported = fixture(false);
        DittoeDiscoveryException capability = assertThrows(DittoeDiscoveryException.class,
                () -> unsupported.service().prepare(
                        draft(explicitSelection("OrderID"), mappings(Map.entry("OrderID", "OrderID")),
                                definition(Map.of("schema", "reporting"))),
                        CUSTOMER_ID));
        assertEquals("UNSUPPORTED_CAPABILITY", capability.code());

        Fixture wrongStrategy = fixture(true);
        JsonObject draft = draft(explicitSelection("OrderID"), mappings(Map.entry("OrderID", "OrderID")),
                definition(Map.of("schema", "reporting")));
        draft.getAsJsonArray("pipelines").get(0).getAsJsonObject()
                .getAsJsonObject("target").addProperty("strategy_id", 9999);
        DittoeDiscoveryException role = assertThrows(DittoeDiscoveryException.class,
                () -> wrongStrategy.service().prepare(draft, CUSTOMER_ID));
        assertEquals("INVALID_STRATEGY_ROLE", role.code());
    }

    @Test
    void rejectsMissingExplicitFieldAndMixedLegacyDraftInput() throws Exception {
        Fixture fixture = fixture(true);
        DittoeDiscoveryException field = assertThrows(DittoeDiscoveryException.class,
                () -> fixture.service().prepare(
                        draft(explicitSelection("ORDERID"), mappings(Map.entry("ORDERID", "OrderID")),
                                definition(Map.of("schema", "reporting"))),
                        CUSTOMER_ID));
        assertEquals("FIELD_NOT_FOUND", field.code());

        ServiceCall mixed = scopedCreateCall(draft(
                explicitSelection("OrderID"), mappings(Map.entry("OrderID", "OrderID")),
                definition(Map.of("schema", "reporting"))));
        mixed.getParams().add("pipeline_metadata_list", new JsonArray());
        DittoeDiscoveryException contract = assertThrows(DittoeDiscoveryException.class,
                () -> SetupOrchestration.validateExclusiveInput(mixed));
        assertEquals("DRAFT_CONTRACT_UNSUPPORTED", contract.code());

        ServiceCall legacy = new ServiceCall(null);
        legacy.setParams(new JsonObject());
        legacy.getParams().add("pipeline_metadata_list", new JsonArray());
        SetupOrchestration.validateExclusiveInput(legacy);
    }

    @Test
    void rejectsClientSuppliedExecutableStrategyPath() throws Exception {
        Fixture fixture = fixture(true);
        JsonObject draft = draft(explicitSelection("OrderID"), mappings(Map.entry("OrderID", "OrderID")),
                definition(Map.of("schema", "reporting")));
        draft.getAsJsonArray("pipelines").get(0).getAsJsonObject()
                .getAsJsonObject("source")
                .addProperty("strategy_path", "client.supplied.Executable");

        DittoeDiscoveryException error = assertThrows(DittoeDiscoveryException.class,
                () -> fixture.service().prepare(draft, CUSTOMER_ID));

        assertEquals("DRAFT_CONTRACT_UNSUPPORTED", error.code());
        assertFalse(error.getMessage().contains("client.supplied"));
    }

    @Test
    void acceptsEnvironmentNameAndRejectsBlankEnvironment() throws Exception {
        Fixture fixture = fixture(true);
        JsonObject valid = draft(explicitSelection("OrderID"), mappings(Map.entry("OrderID", "OrderID")),
                definition(Map.of("schema", "reporting")));

        WizardDraftPreparationService.PreparationResult prepared = fixture.service().prepare(valid, CUSTOMER_ID);
        assertEquals(PERCH_ENVIRONMENT, prepared.perchEnvironment());

        JsonObject blank = valid.deepCopy();
        blank.addProperty("perch_environment", "  ");
        DittoeDiscoveryException error = assertThrows(DittoeDiscoveryException.class,
                () -> fixture.service().prepare(blank, CUSTOMER_ID));
        assertEquals("DRAFT_CONTRACT_UNSUPPORTED", error.code());
    }

    @Test
    void translatesDefinedTargetUpsertKeyThroughExactFieldRename() throws Exception {
        Fixture fixture = fixture(true, UpsertOnConflictStrategy.class);
        JsonObject draft = draft(
                explicitSelection("OrderID", "CustomerName"),
                mappings(
                        Map.entry("OrderID", "OrderKey"),
                        Map.entry("CustomerName", " Customer Display ")),
                definition(Map.of("schema", "reporting")));

        WizardDraftPreparationService.PreparationResult prepared = fixture.service().prepare(draft, CUSTOMER_ID);
        JsonObject targetProperties = prepared.pipelineMetadataList().get(0).getAsJsonObject()
                .getAsJsonObject("targetResourceToProcess")
                .getAsJsonObject("resourceProperties");

        assertEquals("OrderKey", targetProperties.get(MergeStrategy.MERGE_MATCH_COLUMNS).getAsString());
        assertEquals("OrdersArchive_pkey",
                targetProperties.get(UpsertOnConflictStrategy.UPSERT_CONFLICT_CONSTRAINT).getAsString());
        JsonArray mappedFields = prepared.pipelineMetadataList().get(0).getAsJsonObject()
                .getAsJsonArray("S2TMap");
        assertEquals(" Customer Display ", mappedFields.get(1).getAsJsonObject()
                .getAsJsonObject("targetField").get("name").getAsString());
    }

    @Test
    void rejectsDefinedTargetUpsertWhenRequiredSourceKeyWasOmitted() throws Exception {
        Fixture fixture = fixture(true, UpsertOnConflictStrategy.class);
        JsonObject draft = draft(
                explicitSelection("CustomerName"),
                mappings(Map.entry("CustomerName", "CustomerDisplayName")),
                definition(Map.of("schema", "reporting")));

        DittoeDiscoveryException error = assertThrows(DittoeDiscoveryException.class,
                () -> fixture.service().prepare(draft, CUSTOMER_ID));

        assertEquals("INVALID_STRATEGY_CONFIGURATION", error.code());
    }

    @Test
    void rejectsMergeKeysThatCommaSeparatedRuntimeMetadataCannotRepresent() throws Exception {
        for (Class<? extends WriteStrategy> strategyClass
                : List.of(UpsertOnConflictStrategy.class, MergeStrategy.class)) {
            for (String targetKey : List.of(" OrderKey", "OrderKey ", "Order,Key")) {
                Fixture fixture = fixture(true, strategyClass);
                JsonObject draft = draft(
                        explicitSelection("OrderID"),
                        mappings(Map.entry("OrderID", targetKey)),
                        definition(Map.of("schema", "reporting")));

                DittoeDiscoveryException error = assertThrows(DittoeDiscoveryException.class,
                        () -> fixture.service().prepare(draft, CUSTOMER_ID));

                assertEquals("INVALID_STRATEGY_CONFIGURATION", error.code());
            }
        }
    }

    @Test
    void rejectsAmbiguousCommaBearingSourceKeyEvenWhenSplitColumnsAreMapped() throws Exception {
        Fixture fixture = fixture(true, UpsertOnConflictStrategy.class, "A,B,C");
        JsonObject draft = draft(
                explicitSelection("A", "B", "C"),
                mappings(Map.entry("A", "A"), Map.entry("B", "B"), Map.entry("C", "C")),
                definition(Map.of("schema", "reporting")));

        DittoeDiscoveryException error = assertThrows(DittoeDiscoveryException.class,
                () -> fixture.service().prepare(draft, CUSTOMER_ID));

        assertEquals("INVALID_STRATEGY_CONFIGURATION", error.code());
    }

    private static Fixture fixture(boolean supportsNewTarget) throws ExecutionException {
        return fixture(supportsNewTarget, InsertStrategy.class);
    }

    private static Fixture fixture(
            boolean supportsNewTarget,
            Class<? extends WriteStrategy> targetStrategyClass) throws ExecutionException {
        return fixture(supportsNewTarget, targetStrategyClass, "OrderID");
    }

    private static Fixture fixture(
            boolean supportsNewTarget,
            Class<? extends WriteStrategy> targetStrategyClass,
            String mergeMatchColumns) throws ExecutionException {
        FakeServer source = FakeServer.source(mergeMatchColumns);
        FakeServer target = FakeServer.target(supportsNewTarget);
        FakeRepository repository = new FakeRepository(targetStrategyClass);
        DittoeResourceDiscoveryService resolver = new DittoeResourceDiscoveryService(
                repository,
                (connection, role) -> role == DittoeResourceDiscoveryService.Role.SOURCE ? source : target,
                WizardDraftPreparationServiceTest.class.getClassLoader());
        Fixture fixture = new Fixture(resolver);
        return fixture;
    }

    private static JsonObject loadFixture() throws Exception {
        try (InputStreamReader reader = new InputStreamReader(
                WizardDraftPreparationServiceTest.class.getResourceAsStream("/dittoe-wizard-draft-v1.json"),
                StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static JsonObject draft(JsonObject selection, JsonArray mappings, JsonObject definition) {
        JsonObject draft = new JsonObject();
        draft.addProperty("contract_version", 1);
        draft.addProperty("project_id", PROJECT_ID);
        draft.addProperty("name", "Orders orchestration");
        draft.addProperty("description", "Prepared by the wizard");
        draft.addProperty("source_customer_server_id", SOURCE_ID);
        draft.addProperty("target_customer_server_id", TARGET_ID);
        draft.addProperty("perch_environment", PERCH_ENVIRONMENT);

        JsonObject sourceReference = new JsonObject();
        sourceReference.addProperty("customer_server_id", SOURCE_ID);
        sourceReference.addProperty("resource_name", "Orders");
        JsonObject sourceIdentity = new JsonObject();
        sourceIdentity.addProperty("schema", "sales");
        sourceReference.add("identity_properties", sourceIdentity);
        JsonObject source = new JsonObject();
        source.add("resource_reference", sourceReference);
        source.add("field_selection", selection);

        JsonObject target = new JsonObject();
        target.addProperty("mode", "DEFINE");
        target.add("definition", definition);

        JsonObject entry = new JsonObject();
        entry.addProperty("client_entry_id", "50000000-0000-0000-0000-000000000005");
        entry.addProperty("pipeline_name", "Copy Orders");
        entry.add("source", source);
        entry.add("target", target);
        entry.add("field_mappings", mappings);
        JsonArray pipelines = new JsonArray();
        pipelines.add(entry);
        draft.add("pipelines", pipelines);
        return draft;
    }

    private static JsonObject explicitSelection(String... names) {
        JsonObject selection = new JsonObject();
        selection.addProperty("mode", "EXPLICIT");
        JsonArray fields = new JsonArray();
        for (String name : names) {
            fields.add(name);
        }
        selection.add("field_names", fields);
        return selection;
    }

    private static JsonObject allSelection() {
        JsonObject selection = new JsonObject();
        selection.addProperty("mode", "ALL");
        return selection;
    }

    @SafeVarargs
    private static JsonArray mappings(Map.Entry<String, String>... entries) {
        JsonArray mappings = new JsonArray();
        for (Map.Entry<String, String> entry : entries) {
            JsonObject mapping = new JsonObject();
            mapping.addProperty("source_field_name", entry.getKey());
            mapping.addProperty("target_field_name", entry.getValue());
            mappings.add(mapping);
        }
        return mappings;
    }

    private static JsonObject definition(Map<String, String> properties) {
        JsonObject definition = new JsonObject();
        definition.addProperty("resource_name", "OrdersArchive");
        JsonObject propertyJson = new JsonObject();
        properties.forEach(propertyJson::addProperty);
        definition.add("resource_properties", propertyJson);
        return definition;
    }

    private static ServiceCall scopedCreateCall(JsonObject draft) {
        ServiceCall call = new ServiceCall(null);
        call.setType("create_pipeline_metadata_group");
        JsonObject params = new JsonObject();
        params.addProperty("customer_id", CUSTOMER_ID);
        params.add("wizard_draft", draft);
        call.setParams(params);
        return call;
    }

    private static Resource resource(String schema) {
        Resource resource = new Resource();
        resource.setResourceName("Orders");
        resource.setResourceProperties(new LinkedHashMap<>(Map.of("schema", schema)));
        return resource;
    }

    private static final class Fixture {
        private final DittoeResourceDiscoveryService resolver;
        private int protectorCalls;
        private JsonObject protectedPipeline;

        private Fixture(DittoeResourceDiscoveryService resolver) {
            this.resolver = resolver;
        }

        private WizardDraftPreparationService service() {
            return new WizardDraftPreparationService(resolver, (pipeline, sourceId, targetId, encrypt) -> {
                protectorCalls++;
                protectedPipeline = pipeline.deepCopy();
            });
        }
    }

    private static final class FakeRepository implements DittoeDiscoveryRepository {
        private final Class<? extends WriteStrategy> targetStrategyClass;

        private FakeRepository(Class<? extends WriteStrategy> targetStrategyClass) {
            this.targetStrategyClass = targetStrategyClass;
        }
        @Override
        public Optional<SavedConnection> findScopedConnection(
                String customerId,
                String projectId,
                int customerServerId) {
            if (!CUSTOMER_ID.equals(customerId) || !PROJECT_ID.equals(projectId)) {
                return Optional.empty();
            }
            if (customerServerId == SOURCE_ID) {
                return Optional.of(connection(SOURCE_ID, 11, "Source"));
            }
            if (customerServerId == TARGET_ID) {
                return Optional.of(connection(TARGET_ID, 22, "Target"));
            }
            return Optional.empty();
        }

        @Override
        public boolean connectionExists(int customerServerId) {
            return customerServerId == SOURCE_ID || customerServerId == TARGET_ID;
        }

        @Override
        public List<RegisteredStrategy> findStrategies(
                int supportedServerId,
                DittoeResourceDiscoveryService.Role role) {
            if (role == DittoeResourceDiscoveryService.Role.SOURCE && supportedServerId == 11) {
                return List.of(new RegisteredStrategy(101, "Select", SelectStrategy.class.getName(), true));
            }
            if (role == DittoeResourceDiscoveryService.Role.TARGET && supportedServerId == 22) {
                return List.of(new RegisteredStrategy(
                        201, "Write", targetStrategyClass.getName(), true));
            }
            return List.of();
        }

        private static SavedConnection connection(int id, int supportedId, String name) {
            JsonObject properties = new JsonObject();
            properties.addProperty("password", "connection-secret");
            return new SavedConnection(id, supportedId, name, "Database", "PostgreSQL", properties);
        }
    }

    private static final class FakeServer extends IOServer implements
            ResourceCatalog,
            ResourceFieldProvider,
            ResourceIdentityProvider,
            com.everyarrow.dittoe.io.ResourceDependencyProvider,
            NewTargetDefinitionProvider,
            MergePropertyProvider {
        private final List<Resource> resources;
        private final boolean supportsNewTarget;
        private final String mergeMatchColumns;
        private boolean includeXml;
        private boolean includeDotted;
        private com.everyarrow.dittoe.io.FieldNameRules fieldNameRules;

        private FakeServer(Reader reader, Writer writer, int id, String name,
                           List<Resource> resources, boolean supportsNewTarget,
                           String mergeMatchColumns) throws ExecutionException {
            super(reader, writer);
            this.resources = new ArrayList<>(resources);
            this.supportsNewTarget = supportsNewTarget;
            this.mergeMatchColumns = mergeMatchColumns;
            setId(id);
            setName(name);
            setType(ServerType.Database);
            setConnectionDetails(new LinkedHashMap<>(Map.of("password", "connection-secret")));
            setAdditionalProperties(new LinkedHashMap<>());
        }

        private static FakeServer source() throws ExecutionException {
            return source("OrderID");
        }

        private static FakeServer source(String mergeMatchColumns) throws ExecutionException {
            return new FakeServer(new Reader() { }, null, SOURCE_ID, "Source",
                    List.of(resource("Sales"), resource("sales")), false, mergeMatchColumns);
        }

        private static FakeServer target(boolean supportsNewTarget) throws ExecutionException {
            return new FakeServer(null, new Writer() { }, TARGET_ID, "Target", List.of(),
                    supportsNewTarget, "OrderID");
        }

        @Override
        public List<Resource> getResources() {
            catalogReads++;
            return List.copyOf(resources);
        }

        private int catalogReads;

        @Override
        public Map<String, List<String>> getResourcesDependencies(List<Resource> requestedResources) {
            return Map.of();
        }

        @Override
        public Map<String, List<Field>> getResourcesFields(List<Resource> requestedResources) {
            Resource requested = requestedResources.getFirst();
            if (!"sales".equals(requested.getResourceProperties().get("schema"))) {
                return Map.of(requested.getResourceName(), List.of(
                        new Field("OTHER", DataType.String, true)));
            }
            List<Field> fields = new ArrayList<>(List.of(
                    new Field("OrderID", DataType.Integer, false),
                    new Field("orderid", DataType.Integer, true),
                    new Field("CustomerName", DataType.String, true),
                    new Field("CreatedAt", DataType.DateTime, false)));
            if (mergeMatchColumns.contains("A,B")) {
                fields.add(new Field("A", DataType.Integer, false));
                fields.add(new Field("B", DataType.Integer, false));
                fields.add(new Field("A,B", DataType.Integer, false));
                fields.add(new Field("C", DataType.Integer, false));
            }
            if (includeDotted) {
                fields.add(new Field("Emp.StartDate", DataType.String, true));
            }
            if (includeXml) {
                fields.add(new Field("XmlDocument", DataType.XML, true));
            }
            return Map.of(requested.getResourceName(), List.copyOf(fields));
        }

        @Override
        public DataType targetDataType(DataType sourceType) {
            return sourceType == DataType.XML ? DataType.String : sourceType;
        }

        @Override
        public List<String> resourceIdentityPropertyKeys() {
            return List.of("schema");
        }

        @Override
        public Optional<NewTargetDefinition> describeNewTargetDefinition(
                Class<? extends WriteStrategy> writeStrategyType) {
            if (!supportsNewTarget || (writeStrategyType != InsertStrategy.class
                    && writeStrategyType != UpsertOnConflictStrategy.class
                    && writeStrategyType != MergeStrategy.class)) {
                return Optional.empty();
            }
            return Optional.of(new NewTargetDefinition("Table", List.of(
                    new TargetPropertyDescriptor("schema", "Schema", TargetPropertyInputType.TEXT, true)), null, null, fieldNameRules));
        }

        @Override
        public void testConnection() {
        }

        @Override
        public Map<String, Map<String, String>> getPropertiesForMerge(List<Resource> requestedResources) {
            Resource requested = requestedResources.getFirst();
            return Map.of(requested.getResourceName(), Map.of(
                    MergeStrategy.MERGE_MATCH_COLUMNS, mergeMatchColumns,
                    UpsertOnConflictStrategy.UPSERT_CONFLICT_CONSTRAINT, "Orders_pkey"));
        }
    }

    private static final class CapturingPostgresHelper extends PostgresHelper {
        private JsonObject params;

        private CapturingPostgresHelper() {
            super(null);
        }

        @Override
        public JsonObject createPipelineMetadataGroupRecord(ServiceCall serviceCall) {
            params = serviceCall.getParams().deepCopy();
            JsonObject result = new JsonObject();
            result.addProperty("id", "60000000-0000-0000-0000-000000000006");
            return result;
        }
    }
}
