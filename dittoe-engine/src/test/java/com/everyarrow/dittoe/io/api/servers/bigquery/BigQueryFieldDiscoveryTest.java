package com.everyarrow.dittoe.io.api.servers.bigquery;

import com.everyarrow.dittoe.io.QualifiedResourceIdentity;
import com.google.cloud.bigquery.*;
import org.everyarrow.dittoe.schema.DataType;
import org.everyarrow.dittoe.schema.Resource;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BigQueryFieldDiscoveryTest {
    @Test void readsOnlyTheQualifiedTableAndPreservesSchema() throws Exception {
        BigQuery client = mock(BigQuery.class);
        BigQueryServer server = server(client);
        TableId id = TableId.of("project", "sales", "Orders");
        Table table = mock(Table.class);
        when(client.getTable(id)).thenReturn(table);
        when(table.getDefinition()).thenReturn(StandardTableDefinition.of(Schema.of(
                Field.newBuilder("Order.Id", StandardSQLTypeName.INT64).setMode(Field.Mode.REQUIRED).build(),
                Field.of("note", StandardSQLTypeName.STRING))));
        var fields = server.getResourceFields(new QualifiedResourceIdentity("Orders", Map.of("dataset", "sales"))).orElseThrow();
        assertEquals(List.of("Order.Id", "note"), fields.stream().map(org.everyarrow.dittoe.schema.Field::getName).toList());
        assertEquals(DataType.Integer, fields.getFirst().getDataType());
        assertFalse(fields.getFirst().isNullable());
        assertTrue(fields.get(1).isNullable());
        verify(client).getTable(id);
        verifyNoMoreInteractions(client);
    }

    @Test void missingAndProviderFailuresRemainDistinct() throws Exception {
        BigQuery client = mock(BigQuery.class);
        BigQueryServer server = server(client);
        var identity = new QualifiedResourceIdentity("Orders", Map.of("dataset", "sales"));
        assertTrue(server.getResourceFields(identity).isEmpty());
        var denied = new BigQueryException(403, "Permission denied");
        when(client.getTable(TableId.of("project", "sales", "Orders"))).thenThrow(denied);
        assertSame(denied, assertThrows(BigQueryException.class, () -> server.getResourceFields(identity)));
        assertThrows(IllegalArgumentException.class, () -> server.getResourceFields(
                new QualifiedResourceIdentity("Orders", Map.of("dataset", "sales", "project", "other"))));
    }

    @Test void legacyBatchCannotOverwriteSameNamedTablesAcrossDatasets() throws Exception {
        BigQuery client = mock(BigQuery.class);
        BigQueryServer server = server(client);
        Resource first = resource("sales");
        Resource second = resource("archive");
        assertThrows(IllegalArgumentException.class, () -> server.getResourcesFields(List.of(first, second)));
        verifyNoInteractions(client);
    }

    private static Resource resource(String dataset) {
        Resource resource = new Resource();
        resource.setResourceName("Orders");
        resource.setResourceProperties(Map.of("dataset", dataset));
        return resource;
    }

    private static BigQueryServer server(BigQuery client) throws Exception {
        BigQueryServer server = new BigQueryServer(false);
        server.setConnectionDetails(Map.of("project", "project"));
        server.setBigQueryClient(client);
        return server;
    }
}
