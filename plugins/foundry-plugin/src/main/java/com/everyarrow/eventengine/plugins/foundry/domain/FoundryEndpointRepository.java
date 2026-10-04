package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Persists one surface's endpoint set while retaining unchanged registry service identities. */
public final class FoundryEndpointRepository {
    /** The caller owns the transaction when composing this with other database persistence. */
    public void replace(Connection connection, String projectId, String surfaceId, List<DbDiscoveredService> endpoints)
            throws SQLException {
        if (connection.getAutoCommit()) throw new SQLException("Endpoint replacement requires an explicit transaction");
        if (projectId == null || projectId.isBlank() || surfaceId == null || surfaceId.isBlank()) {
            throw new IllegalArgumentException("Project and surface identities are required");
        }
        JsonArray desired = new JsonArray();
        Set<String> identities = new HashSet<>();
        for (DbDiscoveredService endpoint : endpoints) {
            String identity = endpoint.serviceType();
            if (identity == null || identity.isBlank() || !identities.add(identity)) {
                throw new IllegalArgumentException("Endpoint service identities must be non-empty and unique");
            }
            JsonObject row = new JsonObject();
            row.addProperty("service_type", identity);
            row.addProperty("http_method", endpoint.httpMethod());
            row.addProperty("route_path", endpoint.routePath());
            row.addProperty("db_function", endpoint.function());
            row.addProperty("schema_name", endpoint.schema());
            row.addProperty("description", endpoint.description());
            desired.add(row);
        }
        // Artifact storage locks project before surface; use that order here too.
        try (var lock = connection.prepareStatement("SELECT id FROM event_manager.project WHERE id = ?::uuid FOR UPDATE")) {
            lock.setString(1, projectId);
            try (var result = lock.executeQuery()) {
                if (!result.next()) throw new SQLException("Project not found for endpoint replacement");
            }
        }
        try (var lock = connection.prepareStatement("SELECT surface_id FROM event_manager.foundry_project_profile WHERE project_id = ?::uuid AND surface_id = ?::uuid FOR UPDATE")) {
            lock.setString(1, projectId);
            lock.setString(2, surfaceId);
            try (var result = lock.executeQuery()) {
                if (!result.next()) throw new SQLException("Surface not found in project for endpoint replacement");
            }
        }
        try (var duplicates = connection.prepareStatement("""
                SELECT service_type FROM event_manager.project_endpoint
                WHERE project_id = ?::uuid AND surface_id = ?::uuid GROUP BY service_type HAVING COUNT(*) > 1
                """)) {
            duplicates.setString(1, projectId);
            duplicates.setString(2, surfaceId);
            try (var result = duplicates.executeQuery()) {
                if (result.next()) throw new SQLException("Existing endpoint service identities are ambiguous");
            }
        }
        try (var statement = connection.prepareStatement("""
                WITH desired AS (
                    SELECT * FROM jsonb_to_recordset(?::jsonb) AS incoming(
                        service_type text, http_method text, route_path text,
                        db_function text, schema_name text, description text)
                ), saved AS (
                    INSERT INTO event_manager.project_endpoint
                        (id, project_id, surface_id, service_type, http_method, route_path, db_function,
                         schema_name, description, created_at)
                    SELECT COALESCE(existing.id, gen_random_uuid()), ?::uuid, ?::uuid,
                           desired.service_type, desired.http_method, desired.route_path,
                           desired.db_function, desired.schema_name, desired.description,
                           COALESCE(existing.created_at, now())
                    FROM desired
                    LEFT JOIN event_manager.project_endpoint existing
                      ON existing.project_id = ?::uuid AND existing.surface_id = ?::uuid AND existing.service_type = desired.service_type
                    WHERE TRUE
                    ON CONFLICT (id) DO UPDATE SET
                        service_type = EXCLUDED.service_type, http_method = EXCLUDED.http_method,
                        route_path = EXCLUDED.route_path, db_function = EXCLUDED.db_function,
                        schema_name = EXCLUDED.schema_name, description = EXCLUDED.description
                    RETURNING id
                )
                DELETE FROM event_manager.project_endpoint existing
                WHERE existing.project_id = ?::uuid AND existing.surface_id = ?::uuid
                  AND NOT EXISTS (SELECT 1 FROM desired WHERE desired.service_type = existing.service_type)
                """)) {
            statement.setString(1, desired.toString());
            statement.setString(2, projectId);
            statement.setString(3, surfaceId);
            statement.setString(4, projectId);
            statement.setString(5, surfaceId);
            statement.setString(6, projectId);
            statement.setString(7, surfaceId);
            statement.executeUpdate();
        }
    }
}

