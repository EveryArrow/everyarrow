package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** JDBC adapter for the existing connection, project, and strategy registries. */
final class JdbcDittoeDiscoveryRepository implements DittoeDiscoveryRepository {
    @Override
    public Optional<SavedConnection> findScopedConnection(
            String customerId,
            String projectId,
            int customerServerId) {
        try (Connection connection = ConnectionPool.getPostgresConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT DISTINCT
                         cs.id,
                         cs.supported_server_id,
                         cs.name,
                         ss.type,
                         ss.name,
                         COALESCE(cs.connection_properties, '{}'::jsonb)::text
                     FROM connector.customer_server cs
                     JOIN connector.supported_servers ss
                       ON ss.id = cs.supported_server_id
                     JOIN event_manager.project p
                       ON p.customer_id = cs.customer_id
                     WHERE cs.id = ?
                       AND cs.customer_id = ?::uuid
                       AND p.id = ?::uuid
                       AND p.customer_id = ?::uuid
                       AND p.status = 'ACTIVE'
                     """)) {
            statement.setInt(1, customerServerId);
            statement.setString(2, customerId);
            statement.setString(3, projectId);
            statement.setString(4, customerId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                JsonObject connectionProperties = JsonParser.parseString(rows.getString(6)).getAsJsonObject();
                ServerHelper.decryptConnectionDetails(connectionProperties);
                return Optional.of(new SavedConnection(
                        rows.getInt(1),
                        rows.getInt(2),
                        rows.getString(3),
                        rows.getString(4),
                        rows.getString(5),
                        connectionProperties));
            }
        } catch (SQLException | RuntimeException exception) {
            throw discoveryFailure("Unable to resolve the saved connection.", exception);
        }
    }

    @Override
    public boolean connectionExists(int customerServerId) {
        try (Connection connection = ConnectionPool.getPostgresConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT 1
                     FROM connector.customer_server
                     WHERE id = ?
                     """)) {
            statement.setInt(1, customerServerId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        } catch (SQLException exception) {
            throw discoveryFailure("Unable to resolve the saved connection.", exception);
        }
    }

    @Override
    public List<RegisteredStrategy> findStrategies(
            int supportedServerId,
            DittoeResourceDiscoveryService.Role role) {
        List<RegisteredStrategy> strategies = new ArrayList<>();
        try (Connection connection = ConnectionPool.getPostgresConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT id, name, path, is_default
                     FROM connector.server_strategies
                     WHERE supported_server_id = ?
                       AND type = ?
                     ORDER BY is_default DESC, id
                     """)) {
            statement.setInt(1, supportedServerId);
            statement.setString(2, role.registryType());
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    strategies.add(new RegisteredStrategy(
                            rows.getInt(1),
                            rows.getString(2),
                            rows.getString(3),
                            rows.getBoolean(4)));
                }
            }
            return List.copyOf(strategies);
        } catch (SQLException exception) {
            throw discoveryFailure("Unable to resolve registered strategies.", exception);
        }
    }

    private static DittoeDiscoveryException discoveryFailure(String message, Exception cause) {
        return new DittoeDiscoveryException("DISCOVERY_FAILED", message, cause);
    }
}
