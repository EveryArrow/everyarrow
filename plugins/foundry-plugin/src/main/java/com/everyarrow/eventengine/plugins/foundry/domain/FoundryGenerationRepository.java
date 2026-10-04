package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.everyarrow.utilities.db.ConnectionPool;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/** Commits endpoint rows and their generated artifacts as one metadata-database change. */
public final class FoundryGenerationRepository {
    @FunctionalInterface
    public interface Publication<T> {
        T publish(FoundryActiveRegistryPublisher.ActivationCommit commit) throws Exception;
    }

    public <T> T storeAndPublish(String projectId, String surfaceId, List<DbDiscoveredService> endpoints,
                                String registryJson, String postmanJson, Publication<T> publication) throws Exception {
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            connection.setAutoCommit(false);
            String prefix = FoundryRouteNames.validateCurrent(connection, projectId, surfaceId);
            for (DbDiscoveredService endpoint : endpoints) {
                if (!endpoint.routePath().startsWith(prefix + "/")) {
                    throw new IllegalArgumentException("API names changed during generation. Generate again before publishing.");
                }
            }
            return storeAndPublishOwnedConnection(connection, projectId, surfaceId, endpoints,
                    registryJson, postmanJson, publication);
        }
    }

    <T> T storeAndPublishOwnedConnection(Connection connection, String projectId, String surfaceId,
            List<DbDiscoveredService> endpoints, String registryJson, String postmanJson,
            Publication<T> publication) throws Exception {
        connection.setAutoCommit(false);
        try {
            prepare(connection, projectId, surfaceId, endpoints, registryJson, postmanJson);
            // Detect deferred metadata violations before publishing or committing target SQL.
            try (var validation = connection.createStatement()) { validation.execute("SET CONSTRAINTS ALL IMMEDIATE"); }
            return publication.publish(connection::commit);
        } catch (Exception failure) {
            try { connection.rollback(); }
            catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            throw failure;
        }
    }
    public void store(String projectId, String surfaceId, List<DbDiscoveredService> endpoints,
                      String registryJson, String postmanJson) throws SQLException {
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            storeOwnedConnection(connection, projectId, surfaceId, endpoints, registryJson, postmanJson);
        }
    }

    void storeOwnedConnection(Connection connection, String projectId, String surfaceId, List<DbDiscoveredService> endpoints,
                              String registryJson, String postmanJson) throws SQLException {
        connection.setAutoCommit(false);
        try {
            prepare(connection, projectId, surfaceId, endpoints, registryJson, postmanJson);
            connection.commit();
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    private void prepare(Connection connection, String projectId, String surfaceId,
                         List<DbDiscoveredService> endpoints, String registryJson, String postmanJson) throws SQLException {
        new FoundryEndpointRepository().replace(connection, projectId, surfaceId, endpoints);
        FoundryArtifactRepository artifacts = new FoundryArtifactRepository();
        var registry = artifacts.store(connection, projectId, surfaceId, "service_registry", registryJson, "API_GENERATION");
        var collection = artifacts.store(connection, projectId, surfaceId, "postman_collection", postmanJson, "API_GENERATION");
        artifacts.markPublished(connection, projectId, surfaceId, registry);
        artifacts.markPublished(connection, projectId, surfaceId, collection);
    }

}
