package com.everyarrow.dittoe.io;

import com.everyarrow.dittoe.io.api.APIServerConnector;
import com.everyarrow.dittoe.io.api.servers.bigquery.BigQueryServer;
import com.everyarrow.dittoe.io.api.servers.bigquery.BigQueryServerConnector;
import com.everyarrow.dittoe.io.api.servers.bigquery.writer.strategy.DataStoreStrategy;
import com.everyarrow.dittoe.io.api.servers.salesforce.SalesforceServer;
import com.everyarrow.dittoe.io.database.DatabaseServerConnector;
import com.everyarrow.dittoe.io.database.servers.jdbc.JDBCServerConnector;
import com.everyarrow.dittoe.io.database.servers.mysql.MySQLServer;
import com.everyarrow.dittoe.io.database.servers.postgresql.PostgreSQLServer;
import com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.CopyStrategy;
import com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.UpsertOnConflictStrategy;
import com.everyarrow.dittoe.io.database.servers.jdbc.writer.strategy.InsertStrategy;
import com.everyarrow.dittoe.io.file.FileServerConnector;
import com.everyarrow.dittoe.io.file.servers.localfile.LocalFileServer;
import com.everyarrow.dittoe.io.file.servers.s3.S3Server;
import com.everyarrow.dittoe.io.stream.StreamServer;
import com.everyarrow.dittoe.io.stream.StreamServerConnector;
import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import org.junit.jupiter.api.Test;
import org.everyarrow.dittoe.schema.Resource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IOServerCapabilityTest {

    @Test
    void bareIoServerDoesNotAdvertiseOptionalMetadataCapabilities() throws ExecutionException {
        BareIOServer server = new BareIOServer();

        assertFalse(server.supportsRead());
        assertFalse(server.supportsWrite());
        assertTrue(server.getReaderOption().isEmpty());
        assertTrue(server.getWriterOption().isEmpty());
        assertFalse(server.supportsResourceCatalog());
        assertFalse(server.supportsResourceDependencies());
        assertFalse(server.supportsResourceFields());
        assertFalse(server.supportsMergeProperties());
        assertFalse(server.supportsResourcePresentation());
        assertFalse(server.supportsResourceIdentity());
        assertFalse(server.supportsNewTargetDefinition(UnsupportedWriteStrategy.class));
        assertFalse(server.supportsWizardDiscovery());
        assertFalse(server.supportsOrchestrationMetadata());

        assertThrows(UnsupportedOperationException.class, server::requireReader);
        assertThrows(UnsupportedOperationException.class, server::requireWriter);
        assertThrows(UnsupportedOperationException.class, server::getResources);
        assertThrows(UnsupportedOperationException.class, () -> server.getResourcesDependencies(List.of()));
        assertThrows(UnsupportedOperationException.class, () -> server.getResourcesFields(List.of()));
        assertThrows(UnsupportedOperationException.class, () -> server.getPropertiesForMerge(List.of()));
        assertThrows(UnsupportedOperationException.class, server::getResourcePresentation);
        assertThrows(UnsupportedOperationException.class, server::getResourceIdentityPropertyKeys);
        assertTrue(server.getNewTargetDefinition(UnsupportedWriteStrategy.class).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> server.validateNewTargetDefinition(
                UnsupportedWriteStrategy.class, new TargetResourceDefinition("target", Map.of())));
    }

    @Test
    void postgresAdvertisesDatabaseCapabilities() throws ExecutionException {
        PostgreSQLServer sourceServer = new PostgreSQLServer(true);
        PostgreSQLServer targetServer = new PostgreSQLServer(false);

        assertInstanceOf(DatabaseServerConnector.class, sourceServer);
        assertInstanceOf(JDBCServerConnector.class, sourceServer);
        assertTrue(sourceServer.supportsRead());
        assertFalse(sourceServer.supportsWrite());
        assertTrue(sourceServer.getDatabaseReaderOption().isPresent());
        assertTrue(sourceServer.getDatabaseWriterOption().isEmpty());
        assertTrue(sourceServer.getReaderOption().isPresent());
        assertTrue(sourceServer.getWriterOption().isEmpty());
        assertTrue(sourceServer.requireDatabaseReader() instanceof Reader);
        assertTrue(sourceServer.supportsResourceCatalog());
        assertTrue(sourceServer.supportsResourceDependencies());
        assertTrue(sourceServer.supportsResourceFields());
        assertTrue(sourceServer.supportsMergeProperties());
        assertTrue(sourceServer.supportsResourcePresentation());
        assertTrue(sourceServer.supportsResourceIdentity());
        assertTrue(sourceServer.supportsWizardDiscovery());
        assertTrue(sourceServer.supportsOrchestrationMetadata());
        assertEquals("Table", sourceServer.getResourcePresentation().resourceNameLabel());
        assertEquals("schema", sourceServer.getResourcePresentation().resourceProperties().getFirst().key());
        assertEquals(List.of("schema"), sourceServer.getResourceIdentityPropertyKeys());

        Resource publicOrders = resource("Orders", Map.of("schema", "public"));
        Resource auditOrders = resource("Orders", Map.of("schema", "Audit"));
        assertNotEquals(sourceServer.getQualifiedResourceIdentity(publicOrders),
                sourceServer.getQualifiedResourceIdentity(auditOrders));
        assertEquals("Audit", sourceServer.getQualifiedResourceIdentity(auditOrders)
                .identityProperties().get("schema"));
        assertFalse(sourceServer.supportsNewTargetDefinition(InsertStrategy.class));

        assertFalse(targetServer.supportsRead());
        assertTrue(targetServer.supportsWrite());
        assertTrue(targetServer.getDatabaseReaderOption().isEmpty());
        assertTrue(targetServer.getDatabaseWriterOption().isPresent());
        assertTrue(targetServer.getReaderOption().isEmpty());
        assertTrue(targetServer.getWriterOption().isPresent());
        assertTrue(targetServer.requireDatabaseWriter() instanceof Writer);
        assertTrue(targetServer.supportsResourceCatalog());
        assertTrue(targetServer.supportsResourceDependencies());
        assertTrue(targetServer.supportsResourceFields());
        assertTrue(targetServer.supportsMergeProperties());
        assertTrue(targetServer.supportsResourcePresentation());
        assertTrue(targetServer.supportsWizardDiscovery());
        assertTrue(targetServer.supportsOrchestrationMetadata());
        assertTrue(targetServer.supportsNewTargetDefinition(InsertStrategy.class));
        assertTrue(targetServer.supportsNewTargetDefinition(UpsertOnConflictStrategy.class));
        assertFalse(targetServer.supportsNewTargetDefinition(CopyStrategy.class));
        NewTargetDefinition postgresDefinition = targetServer.getNewTargetDefinition(InsertStrategy.class).orElseThrow();
        assertEquals("schema", postgresDefinition.requiredProperties().getFirst().key());
        assertEquals(TargetPropertyInputType.TEXT, postgresDefinition.requiredProperties().getFirst().inputType());
        assertTrue(postgresDefinition.requiredProperties().getFirst().required());
        assertThrows(IllegalArgumentException.class, () -> targetServer.validateNewTargetDefinition(
                InsertStrategy.class, new TargetResourceDefinition("Orders", Map.of())));
        assertThrows(IllegalArgumentException.class, () -> targetServer.validateNewTargetDefinition(
                InsertStrategy.class,
                new TargetResourceDefinition("Orders", Map.of("schema", "Reporting", "owner", "browser"))));
        TargetResourceDefinition postgresTarget = targetServer.validateNewTargetDefinition(
                InsertStrategy.class,
                new TargetResourceDefinition("Orders", Map.of("schema", "Reporting")));
        assertEquals("Orders", postgresTarget.resourceName());
        assertEquals("Reporting", postgresTarget.resourceProperties().get("schema"));
    }

    @Test
    void mysqlAdvertisesDatabaseAndWizardCapabilities() throws ExecutionException {
        MySQLServer sourceServer = new MySQLServer(true);
        MySQLServer targetServer = new MySQLServer(false);

        assertInstanceOf(DatabaseServerConnector.class, sourceServer);
        assertInstanceOf(JDBCServerConnector.class, sourceServer);
        assertTrue(sourceServer.supportsRead());
        assertFalse(sourceServer.supportsWrite());
        assertTrue(sourceServer.getDatabaseReaderOption().isPresent());
        assertTrue(sourceServer.getDatabaseWriterOption().isEmpty());
        assertTrue(sourceServer.supportsResourceCatalog());
        assertTrue(sourceServer.supportsResourceDependencies());
        assertTrue(sourceServer.supportsResourceFields());
        assertTrue(sourceServer.supportsMergeProperties());
        assertTrue(sourceServer.supportsResourcePresentation());
        assertTrue(sourceServer.supportsWizardDiscovery());
        assertTrue(sourceServer.supportsOrchestrationMetadata());
        assertEquals("Table", sourceServer.getResourcePresentation().resourceNameLabel());
        assertEquals("schema", sourceServer.getResourcePresentation().resourceProperties().getFirst().key());

        assertFalse(targetServer.supportsRead());
        assertTrue(targetServer.supportsWrite());
        assertTrue(targetServer.getDatabaseReaderOption().isEmpty());
        assertTrue(targetServer.getDatabaseWriterOption().isPresent());
        assertTrue(targetServer.supportsResourceCatalog());
        assertTrue(targetServer.supportsResourceDependencies());
        assertTrue(targetServer.supportsResourceFields());
        assertTrue(targetServer.supportsMergeProperties());
        assertTrue(targetServer.supportsResourcePresentation());
        assertTrue(targetServer.supportsWizardDiscovery());
        assertTrue(targetServer.supportsOrchestrationMetadata());
    }

    @Test
    void fileServersAdvertiseReadWriteAndMetadataCapabilities() throws ExecutionException {
        LocalFileServer localSource = new LocalFileServer(true);
        LocalFileServer localTarget = new LocalFileServer(false);
        S3Server s3Source = new S3Server(true);
        S3Server s3Target = new S3Server(false);

        assertInstanceOf(FileServerConnector.class, localSource);
        assertTrue(localSource.supportsRead());
        assertFalse(localSource.supportsWrite());
        assertTrue(localSource.getFileReaderOption().isPresent());
        assertTrue(localSource.getFileWriterOption().isEmpty());
        assertTrue(localSource.getReaderOption().isPresent());
        assertTrue(localSource.getWriterOption().isEmpty());
        assertTrue(localSource.requireFileReader() instanceof Reader);
        assertTrue(localSource.supportsResourceCatalog());
        assertTrue(localSource.supportsResourceDependencies());
        assertTrue(localSource.supportsResourceFields());
        assertTrue(localSource.supportsMergeProperties());
        assertTrue(localSource.supportsResourcePresentation());
        assertTrue(localSource.supportsResourceIdentity());
        assertTrue(localSource.supportsWizardDiscovery());
        assertTrue(localSource.supportsOrchestrationMetadata());
        assertEquals("File", localSource.getResourcePresentation().resourceNameLabel());
        assertTrue(localSource.getResourcePresentation().resourceProperties().isEmpty());
        assertTrue(localSource.getResourceIdentityPropertyKeys().isEmpty());

        assertTrue(localTarget.supportsWrite());
        assertFalse(localTarget.supportsRead());
        assertTrue(localTarget.getFileReaderOption().isEmpty());
        assertTrue(localTarget.getFileWriterOption().isPresent());
        assertTrue(localTarget.getReaderOption().isEmpty());
        assertTrue(localTarget.getWriterOption().isPresent());
        assertTrue(s3Source.supportsRead());
        assertFalse(s3Source.supportsWrite());
        assertTrue(s3Source.getFileReaderOption().isPresent());
        assertTrue(s3Source.getFileWriterOption().isEmpty());
        assertTrue(s3Source.getReaderOption().isPresent());
        assertTrue(s3Source.getWriterOption().isEmpty());
        assertTrue(s3Source.supportsResourceCatalog());
        assertTrue(s3Source.supportsResourceDependencies());
        assertTrue(s3Source.supportsResourceFields());
        assertTrue(s3Source.supportsMergeProperties());
        assertTrue(s3Source.supportsResourcePresentation());
        assertTrue(s3Source.supportsResourceIdentity());
        assertTrue(s3Source.supportsWizardDiscovery());
        assertTrue(s3Source.supportsOrchestrationMetadata());
        assertEquals("Object", s3Source.getResourcePresentation().resourceNameLabel());
        assertEquals("bucket", s3Source.getResourcePresentation().resourceProperties().getFirst().key());
        assertEquals(List.of("bucket", "objectKey"), s3Source.getResourceIdentityPropertyKeys());
        QualifiedResourceIdentity upperCaseObject = s3Source.getQualifiedResourceIdentity(resource(
                "Orders.csv", Map.of("bucket", "data-bucket", "objectKey", "Inbound/Orders.csv")));
        QualifiedResourceIdentity lowerCaseObject = s3Source.getQualifiedResourceIdentity(resource(
                "Orders.csv", Map.of("bucket", "data-bucket", "objectKey", "inbound/orders.csv")));
        assertNotEquals(upperCaseObject, lowerCaseObject);
        assertEquals("Inbound/Orders.csv", upperCaseObject.identityProperties().get("objectKey"));
        assertThrows(IllegalArgumentException.class, () -> s3Source.getQualifiedResourceIdentity(
                resource("Orders.csv", Map.of("bucket", "data-bucket"))));
        assertFalse(s3Source.supportsNewTargetDefinition(
                com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy.class));
        assertTrue(s3Target.supportsWrite());
        assertFalse(s3Target.supportsRead());
        assertTrue(s3Target.getFileReaderOption().isEmpty());
        assertTrue(s3Target.getFileWriterOption().isPresent());
        assertTrue(s3Target.getReaderOption().isEmpty());
        assertTrue(s3Target.getWriterOption().isPresent());
        assertTrue(s3Target.supportsNewTargetDefinition(
                com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy.class));
        assertFalse(s3Target.supportsNewTargetDefinition(UnsupportedWriteStrategy.class));
        assertThrows(IllegalArgumentException.class, () -> s3Target.validateNewTargetDefinition(
                com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy.class,
                new TargetResourceDefinition("Exports/Orders.csv", Map.of())));
        assertThrows(IllegalArgumentException.class, () -> s3Target.validateNewTargetDefinition(
                com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy.class,
                new TargetResourceDefinition("Exports/Orders.csv",
                        Map.of("bucket", "target-bucket", "objectKey", "Exports/Orders.csv"))));
        TargetResourceDefinition s3TargetDefinition = s3Target.validateNewTargetDefinition(
                com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy.class,
                new TargetResourceDefinition("Exports/Orders.CSV", Map.of("bucket", "target-bucket")));
        assertEquals("Exports/Orders.CSV", s3TargetDefinition.resourceName());
        assertEquals("Exports/Orders.CSV", s3TargetDefinition.resourceProperties().get("objectKey"));
        assertThrows(IllegalArgumentException.class, () -> s3Target.validateNewTargetDefinition(
                com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy.class,
                new TargetResourceDefinition("Exports/Orders.json", Map.of("bucket", "target-bucket"))));
        TargetResourceDefinition suggestedS3Target = s3Target.suggestNewTargetDefinition(
                com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy.class,
                resource("Inbound/Orders.JSON", Map.of("bucket", "source-bucket", "objectKey", "Inbound/Orders.JSON")))
                .orElseThrow();
        assertEquals("Inbound/Orders.csv", suggestedS3Target.resourceName());
        assertTrue(suggestedS3Target.resourceProperties().isEmpty());
    }

    @Test
    void apiServersAdvertiseFamilyAndBackendCapabilities() throws ExecutionException {
        BigQueryServer bigQuerySource = new BigQueryServer(true);
        BigQueryServer bigQueryTarget = new BigQueryServer(false) {
            @Override
            protected boolean datasetExists(String dataset) {
                return "SalesData".equals(dataset);
            }
        };
        SalesforceServer salesforceSource = new SalesforceServer(true);
        SalesforceServer salesforceTarget = new SalesforceServer(false);

        assertInstanceOf(APIServerConnector.class, bigQuerySource);
        assertInstanceOf(BigQueryServerConnector.class, bigQuerySource);
        assertTrue(bigQuerySource.supportsRead());
        assertFalse(bigQuerySource.supportsWrite());
        assertTrue(bigQuerySource.getAPIReaderOption().isPresent());
        assertTrue(bigQuerySource.getAPIWriterOption().isEmpty());
        assertTrue(bigQuerySource.requireAPIReader() instanceof Reader);
        assertTrue(bigQuerySource.supportsResourceCatalog());
        assertTrue(bigQuerySource.supportsResourceDependencies());
        assertTrue(bigQuerySource.supportsResourceFields());
        assertTrue(bigQuerySource.supportsMergeProperties());
        assertTrue(bigQuerySource.supportsResourcePresentation());
        assertTrue(bigQuerySource.supportsResourceIdentity());
        assertTrue(bigQuerySource.supportsWizardDiscovery());
        assertTrue(bigQuerySource.supportsOrchestrationMetadata());
        assertEquals("Table", bigQuerySource.getResourcePresentation().resourceNameLabel());
        assertEquals("dataset", bigQuerySource.getResourcePresentation().resourceProperties().getFirst().key());
        assertEquals(List.of("dataset"), bigQuerySource.getResourceIdentityPropertyKeys());
        QualifiedResourceIdentity salesOrders = bigQuerySource.getQualifiedResourceIdentity(
                resource("Orders", Map.of("dataset", "Sales")));
        QualifiedResourceIdentity archiveOrders = bigQuerySource.getQualifiedResourceIdentity(
                resource("Orders", Map.of("dataset", "Archive")));
        assertNotEquals(salesOrders, archiveOrders);
        assertEquals("Sales", salesOrders.identityProperties().get("dataset"));
        assertFalse(bigQuerySource.supportsNewTargetDefinition(DataStoreStrategy.class));

        assertFalse(bigQueryTarget.supportsRead());
        assertTrue(bigQueryTarget.supportsWrite());
        assertTrue(bigQueryTarget.getAPIReaderOption().isEmpty());
        assertTrue(bigQueryTarget.getAPIWriterOption().isPresent());
        assertTrue(bigQueryTarget.requireAPIWriter() instanceof Writer);
        assertTrue(bigQueryTarget.supportsNewTargetDefinition(DataStoreStrategy.class));
        assertFalse(bigQueryTarget.supportsNewTargetDefinition(UnsupportedWriteStrategy.class));
        NewTargetDefinition bigQueryDefinition = bigQueryTarget.getNewTargetDefinition(DataStoreStrategy.class)
                .orElseThrow();
        assertEquals("dataset", bigQueryDefinition.requiredProperties().getFirst().key());
        assertEquals(TargetPropertyInputType.SELECT, bigQueryDefinition.requiredProperties().getFirst().inputType());
        assertTrue(bigQueryDefinition.requiredProperties().getFirst().required());
        assertThrows(IllegalArgumentException.class, () -> bigQueryTarget.validateNewTargetDefinition(
                DataStoreStrategy.class, new TargetResourceDefinition("Orders", Map.of())));
        assertThrows(IllegalArgumentException.class, () -> bigQueryTarget.validateNewTargetDefinition(
                DataStoreStrategy.class,
                new TargetResourceDefinition("Orders", Map.of("dataset", "SalesData", "project", "browser"))));
        TargetResourceDefinition bigQueryTargetDefinition = bigQueryTarget.validateNewTargetDefinition(
                DataStoreStrategy.class,
                new TargetResourceDefinition("Orders", Map.of("dataset", "SalesData")));
        assertEquals("SalesData", bigQueryTargetDefinition.resourceProperties().get("dataset"));
        assertThrows(IllegalArgumentException.class, () -> bigQueryTarget.validateNewTargetDefinition(
                DataStoreStrategy.class,
                new TargetResourceDefinition("unsafe.table", Map.of("dataset", "SalesData"))));

        assertInstanceOf(APIServerConnector.class, salesforceSource);
        assertTrue(salesforceSource.supportsRead());
        assertFalse(salesforceSource.supportsWrite());
        assertTrue(salesforceSource.getAPIReaderOption().isPresent());
        assertTrue(salesforceSource.getAPIWriterOption().isEmpty());
        assertFalse(salesforceSource.supportsResourceCatalog());
        assertFalse(salesforceSource.supportsResourceDependencies());
        assertFalse(salesforceSource.supportsResourceFields());
        assertFalse(salesforceSource.supportsMergeProperties());
        assertFalse(salesforceSource.supportsResourcePresentation());
        assertFalse(salesforceSource.supportsResourceIdentity());
        assertFalse(salesforceSource.supportsNewTargetDefinition(UnsupportedWriteStrategy.class));
        assertFalse(salesforceSource.supportsWizardDiscovery());
        assertFalse(salesforceSource.supportsOrchestrationMetadata());
        assertThrows(UnsupportedOperationException.class, salesforceSource::getResources);
        assertThrows(UnsupportedOperationException.class, () -> salesforceSource.getResourcesDependencies(List.of()));
        assertThrows(UnsupportedOperationException.class, () -> salesforceSource.getResourcesFields(List.of()));
        assertThrows(UnsupportedOperationException.class, () -> salesforceSource.getPropertiesForMerge(List.of()));
        assertThrows(UnsupportedOperationException.class, salesforceSource::getResourcePresentation);

        assertFalse(salesforceTarget.supportsRead());
        assertTrue(salesforceTarget.supportsWrite());
        assertTrue(salesforceTarget.getAPIReaderOption().isEmpty());
        assertTrue(salesforceTarget.getAPIWriterOption().isPresent());
        assertFalse(salesforceTarget.supportsNewTargetDefinition(UnsupportedWriteStrategy.class));
    }

    @Test
    void streamServersAdvertiseFamilyCapabilitiesWithoutExtraMetadata() throws ExecutionException {
        BareStreamServer server = new BareStreamServer();

        assertInstanceOf(StreamServerConnector.class, server);
        assertFalse(server.supportsRead());
        assertFalse(server.supportsWrite());
        assertTrue(server.getStreamReaderOption().isEmpty());
        assertTrue(server.getStreamWriterOption().isEmpty());
        assertThrows(UnsupportedOperationException.class, server::requireStreamReader);
        assertThrows(UnsupportedOperationException.class, server::requireStreamWriter);
        assertFalse(server.supportsResourceCatalog());
        assertFalse(server.supportsResourceDependencies());
        assertFalse(server.supportsResourceFields());
        assertFalse(server.supportsMergeProperties());
        assertFalse(server.supportsResourcePresentation());
        assertFalse(server.supportsResourceIdentity());
        assertFalse(server.supportsNewTargetDefinition(UnsupportedWriteStrategy.class));
        assertFalse(server.supportsWizardDiscovery());
        assertFalse(server.supportsOrchestrationMetadata());
    }

    private static class BareIOServer extends IOServer {
        private BareIOServer() throws ExecutionException {
            super(null, null);
        }

        @Override
        public void testConnection() {
            // no-op
        }
    }

    private static class BareStreamServer extends StreamServer {
        private BareStreamServer() throws ExecutionException {
            super(null, null);
        }

        @Override
        public void testConnection() {
            // no-op
        }
    }

    private static Resource resource(String resourceName, Map<String, String> properties) {
        Resource resource = new Resource();
        resource.setResourceName(resourceName);
        resource.setResourceProperties(properties);
        return resource;
    }

    private static class UnsupportedWriteStrategy extends WriteStrategy {
        private UnsupportedWriteStrategy() throws ExecutionException {
            super();
        }

        @Override
        public void write() {
            // no-op test strategy
        }
    }
}
