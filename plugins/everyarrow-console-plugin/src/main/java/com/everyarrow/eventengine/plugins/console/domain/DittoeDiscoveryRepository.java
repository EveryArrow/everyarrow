package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.Optional;

/** Read-only access to the saved connection and registered strategy sources of truth. */
interface DittoeDiscoveryRepository {
    Optional<SavedConnection> findScopedConnection(
            String customerId,
            String projectId,
            int customerServerId);

    boolean connectionExists(int customerServerId);

    List<RegisteredStrategy> findStrategies(int supportedServerId, DittoeResourceDiscoveryService.Role role);

    record SavedConnection(
            int customerServerId,
            int supportedServerId,
            String name,
            String fadsType,
            String connectorName,
            JsonObject connectionProperties) {
        public SavedConnection {
            connectionProperties = connectionProperties == null
                    ? new JsonObject()
                    : connectionProperties.deepCopy();
        }
    }

    record RegisteredStrategy(
            int id,
            String name,
            String classPath,
            boolean defaultStrategy) {
    }
}
