package com.everyarrow.dittoe.io.api.servers.bigquery;

import com.everyarrow.dittoe.io.TargetDefinitionException;
import com.everyarrow.dittoe.io.ResourceDiscoveryProgress;
import com.everyarrow.dittoe.io.TargetResourceDefinition;
import com.everyarrow.dittoe.io.api.servers.bigquery.writer.strategy.DataStoreStrategy;
import com.google.cloud.bigquery.BigQueryException;
import com.google.cloud.bigquery.StandardSQLTypeName;
import org.everyarrow.dittoe.schema.DataType;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.List;
import com.google.api.gax.paging.Page;
import com.google.cloud.bigquery.BigQuery;
import com.google.cloud.bigquery.Dataset;
import com.google.cloud.bigquery.DatasetId;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryTargetValidationTest {
    @Test
    @SuppressWarnings("unchecked")
    void resourceCatalogDoesNotRunUnusedPrimaryKeyQueries() throws Exception {
        BigQueryServer server = new BigQueryServer(false);
        server.setConnectionDetails(Map.of("project", "project"));
        BigQuery client = mock(BigQuery.class);
        server.setBigQueryClient(client);
        Page<Dataset> datasets = mock(Page.class);
        Dataset dataset = mock(Dataset.class);
        when(dataset.getDatasetId()).thenReturn(DatasetId.of("project", "demo"));
        when(client.listDatasets("project")).thenReturn(datasets);
        when(datasets.iterateAll()).thenReturn(List.of(dataset));
        Page<com.google.cloud.bigquery.Table> tables = mock(Page.class);
        com.google.cloud.bigquery.Table table = mock(com.google.cloud.bigquery.Table.class);
        var tableId = com.google.cloud.bigquery.TableId.of("project", "demo", "Orders");
        when(table.getTableId()).thenReturn(tableId);
        when(table.getDefinition()).thenReturn(com.google.cloud.bigquery.StandardTableDefinition.of(
                com.google.cloud.bigquery.Schema.of(com.google.cloud.bigquery.Field.of("id", StandardSQLTypeName.INT64))));
        when(client.listTables("demo")).thenReturn(tables);
        when(tables.iterateAll()).thenReturn(List.of(table));
        var updates = new java.util.ArrayList<ResourceDiscoveryProgress>();
        when(client.getTable(tableId)).thenAnswer(invocation -> {
            assertEquals(new ResourceDiscoveryProgress("Reading table metadata: demo.Orders", 0), updates.getLast());
            return table;
        });
        var resources = server.getResourcesWithProgress(updates::add);
        assertEquals(List.of(
                new ResourceDiscoveryProgress("Discovering BigQuery datasets", 0),
                new ResourceDiscoveryProgress("Listing tables in dataset demo", 0),
                new ResourceDiscoveryProgress("Reading table metadata: demo.Orders", 0),
                new ResourceDiscoveryProgress("Discovered table: demo.Orders", 1),
                new ResourceDiscoveryProgress("BigQuery catalog loaded", 1)), updates);
        assertEquals(1, resources.size());
        assertEquals("Orders", resources.getFirst().getResourceName());
        assertEquals("demo", resources.getFirst().getResourceProperties().get("dataset"));
        verify(client).listDatasets("project");
        verify(client).listTables("demo");
        verify(client).getTable(tableId);
        verifyNoMoreInteractions(client);
    }

    @Test
    void wizardDefinesTablesInExistingDatasetsAndRejectsProvisioningProperties() throws Exception {
        BigQueryServer server = new BigQueryServer(false) {
            @Override protected boolean datasetExists(String dataset) { return "existing".equals(dataset); }
        };
        var descriptor = server.describeNewTargetDefinition(DataStoreStrategy.class).orElseThrow();
        assertNull(descriptor.creation());
        assertEquals(List.of("dataset"), descriptor.requiredProperties().stream().map(property -> property.key()).toList());
        var validated = server.validateNewTargetDefinition(DataStoreStrategy.class,
                new TargetResourceDefinition("NewTable", Map.of("dataset", "existing")));
        assertEquals(Map.of("dataset", "existing"), validated.resourceProperties());
        assertThrows(TargetDefinitionException.class, () -> server.validateNewTargetDefinition(DataStoreStrategy.class,
                new TargetResourceDefinition("NewTable", Map.of("dataset", "missing"))));
        for (Map<String, String> properties : List.of(
                Map.of("dataset", "existing", "createDatasetIfMissing", "true", "datasetLocation", "US"),
                Map.of("dataset", "existing", "createDatasetIfMissing", "false"),
                Map.of("dataset", "existing", "datasetLocation", "US"))) {
            assertThrows(IllegalArgumentException.class, () -> server.validateNewTargetDefinition(DataStoreStrategy.class,
                    new TargetResourceDefinition("NewTable", properties)));
        }
    }
    @Test
    void creationIsExplicitRoleAwareAndVerified() throws Exception {
        BigQueryServer server = new BigQueryServer(true);
        server.setConnectionDetails(Map.of("project", "project"));
        BigQuery client = mock(BigQuery.class);
        server.setBigQueryClient(client);
        org.everyarrow.dittoe.schema.Resource resource = new org.everyarrow.dittoe.schema.Resource();
        resource.setResourceProperties(Map.of("dataset", "new_dataset", "createDatasetIfMissing", "true", "datasetLocation", "US"));
        DatasetId id = DatasetId.of("project", "new_dataset");
        assertDoesNotThrow(() -> server.validateResourcePrerequisites(resource, false));
        verify(client, never()).create(any(com.google.cloud.bigquery.DatasetInfo.class));
        assertThrows(TargetDefinitionException.class, () -> server.validateResourcePrerequisites(resource, true));
        Dataset created = mock(Dataset.class);
        when(created.getLocation()).thenReturn("US");
        when(client.getDataset(id)).thenReturn(null, null, created);
        server.prepareTargetResource(resource);
        verify(client).create(argThat((com.google.cloud.bigquery.DatasetInfo info) ->
                info.getDatasetId().equals(id) && "US".equals(info.getLocation())));
    }

    @Test
    void concurrentCreationIsRecheckedAndPermissionFailuresAreSafe() throws Exception {
        BigQueryServer server = new BigQueryServer(true);
        server.setConnectionDetails(Map.of("project", "project"));
        BigQuery client = mock(BigQuery.class);
        server.setBigQueryClient(client);
        org.everyarrow.dittoe.schema.Resource resource = new org.everyarrow.dittoe.schema.Resource();
        resource.setResourceProperties(Map.of("dataset", "new_dataset", "createDatasetIfMissing", "true", "datasetLocation", "US"));
        DatasetId id = DatasetId.of("project", "new_dataset");
        Dataset existing = mock(Dataset.class);
        when(existing.getLocation()).thenReturn("US");
        when(client.getDataset(id)).thenReturn(null, null, existing);
        when(client.create(any(com.google.cloud.bigquery.DatasetInfo.class))).thenThrow(new BigQueryException(409, "conflict"));
        assertDoesNotThrow(() -> server.prepareTargetResource(resource));
        when(client.getDataset(id)).thenReturn(null);
        BigQueryException providerFailure = new BigQueryException(403, "private-secret");
        when(client.create(any(com.google.cloud.bigquery.DatasetInfo.class))).thenThrow(providerFailure);
        TargetDefinitionException failure = assertThrows(TargetDefinitionException.class, () -> server.prepareTargetResource(resource));
        assertFalse(failure.toString().contains("private-secret"));
        assertSame(providerFailure, failure.getCause());
    }
    @Test
    void creationPrerequisiteValidationPreservesProviderCause() throws Exception {
        BigQueryServer server = new BigQueryServer(false);
        server.setConnectionDetails(Map.of("project", "project"));
        BigQuery client = mock(BigQuery.class);
        server.setBigQueryClient(client);
        BigQueryException providerFailure = new BigQueryException(403, "private-provider-detail");
        when(client.getDataset(DatasetId.of("project", "dataset"))).thenThrow(providerFailure);
        org.everyarrow.dittoe.schema.Resource resource = new org.everyarrow.dittoe.schema.Resource();
        resource.setResourceProperties(Map.of("dataset", "dataset", "createDatasetIfMissing", "true", "datasetLocation", "US"));
        TargetDefinitionException failure = assertThrows(TargetDefinitionException.class,
                () -> server.validateResourcePrerequisites(resource, false));
        assertSame(providerFailure, failure.getCause());
        assertFalse(failure.getMessage().contains("private-provider-detail"));
    }

    @Test
    void genericServerContractChecksDatasetPrerequisites() throws Exception {
        com.everyarrow.dittoe.io.ServerConnector server = new BigQueryServer(true) {
            @Override protected boolean datasetExists(String dataset) { return "existing".equals(dataset); }
        };
        org.everyarrow.dittoe.schema.Resource resource = new org.everyarrow.dittoe.schema.Resource();
        resource.setResourceProperties(Map.of("dataset", "existing"));
        assertDoesNotThrow(() -> server.validateResourcePrerequisites(resource));
        resource.setResourceProperties(Map.of("dataset", "missing"));
        assertThrows(TargetDefinitionException.class, () -> server.validateResourcePrerequisites(resource));
        resource.setResourceProperties(Map.of("dataset", "invalid-name"));
        assertThrows(TargetDefinitionException.class, () -> server.validateResourcePrerequisites(resource));
    }

    @Test
    void listsDatasetsWithoutRequiringTablesAndKeepsFailuresExplicit() throws Exception {
        BigQueryServer server = new BigQueryServer(false);
        server.setConnectionDetails(Map.of("project", "test-project"));
        BigQuery client = mock(BigQuery.class);
        server.setBigQueryClient(client);
        @SuppressWarnings("unchecked")
        Page<Dataset> page = mock(Page.class);
        Dataset empty = mock(Dataset.class);
        when(empty.getDatasetId()).thenReturn(DatasetId.of("test-project", "empty_dataset"));
        when(client.listDatasets("test-project")).thenReturn(page);
        when(page.iterateAll()).thenReturn(List.of(empty));
        assertEquals(List.of("empty_dataset"), server.discoverTargetPropertyOptions("dataset"));
        verify(client).listDatasets("test-project");
        verifyNoMoreInteractions(client);
        when(page.iterateAll()).thenReturn(List.of());
        assertEquals(List.of(), server.discoverTargetPropertyOptions("dataset"));
        BigQueryException providerFailure = new BigQueryException(403, "private detail");
        when(client.listDatasets("test-project")).thenThrow(providerFailure);
        TargetDefinitionException error = assertThrows(TargetDefinitionException.class,
                () -> server.discoverTargetPropertyOptions("dataset"));
        assertTrue(error.getMessage().contains("permissions"));
        assertFalse(error.getMessage().contains("private detail"));
        assertSame(providerFailure, error.getCause());
    }

    @Test
    void rejectsInvalidDatasetBeforeAnyLookup() throws Exception {
        BigQueryServer server = new BigQueryServer(false) {
            @Override protected boolean datasetExists(String dataset) {
                throw new AssertionError("Invalid name must not reach Google");
            }
        };
        for (String name : new String[]{"TestDemo-9-6-2026", "a.b", " a", "a/", "a".repeat(1025)}) {
            assertThrows(TargetDefinitionException.class, () -> server.validateNewTargetDefinition(
                    DataStoreStrategy.class, new TargetResourceDefinition("Orders", Map.of("dataset", name))));
        }
    }

    @Test
    void requiresAnExistingDatasetWithoutCreatingOne() throws Exception {
        BigQueryServer server = new BigQueryServer(false) {
            @Override protected boolean datasetExists(String dataset) { return dataset.equals("TestDemo_9_6_2026"); }
        };
        assertDoesNotThrow(() -> server.validateNewTargetDefinition(DataStoreStrategy.class,
                new TargetResourceDefinition("Orders", Map.of("dataset", "TestDemo_9_6_2026"))));
        assertThrows(TargetDefinitionException.class, () -> server.validateExistingDataset("missing"));
    }

    @Test
    void providerErrorsPreserveNestedCausesAndKeepSummaryUserSafe() throws Exception {
        java.net.UnknownHostException dnsFailure = new java.net.UnknownHostException("oauth2.googleapis.com");
        BigQueryException providerFailure = new BigQueryException(0, "private-provider-detail", dnsFailure);
        BigQueryServer server = new BigQueryServer(false) {
            @Override protected boolean datasetExists(String dataset) {
                throw providerFailure;
            }
        };
        TargetDefinitionException error = assertThrows(TargetDefinitionException.class,
                () -> server.validateExistingDataset("dataset"));
        assertTrue(error.getMessage().contains("permissions"));
        assertFalse(error.toString().contains("private-provider-detail"));
        assertSame(providerFailure, error.getCause());
        assertSame(dnsFailure, error.getCause().getCause());
        var execution = new com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException(error);
        var behavior = new com.everyarrow.dittoe.pipelines.execution.abstraction.BehaviorException(execution);
        var outer = new com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException(behavior);
        assertSame(dnsFailure, outer.getCause().getCause().getCause().getCause().getCause());
        java.io.StringWriter diagnostic = new java.io.StringWriter();
        outer.printStackTrace(new java.io.PrintWriter(diagnostic));
        assertTrue(diagnostic.toString().contains("UnknownHostException: oauth2.googleapis.com"));
    }

    @Test
    void xmlUsesStringWithoutChangingReverseDiscoveryOrHidingUnsupportedTypes() throws Exception {
        BigQueryServer server = new BigQueryServer(false);
        assertEquals(DataType.String, server.getTargetDataType(DataType.XML));
        assertEquals(StandardSQLTypeName.STRING, BigQueryServer.dataTypeToStandardSQLType(DataType.XML));
        assertEquals(DataType.String, BigQueryServer.standardSQLTypeToDataType(StandardSQLTypeName.STRING));
        assertThrows(IllegalArgumentException.class, () -> BigQueryServer.dataTypeToStandardSQLType(DataType.Array));
        assertThrows(IllegalArgumentException.class, () -> BigQueryServer.dataTypeToStandardSQLType(null));
    }
}
