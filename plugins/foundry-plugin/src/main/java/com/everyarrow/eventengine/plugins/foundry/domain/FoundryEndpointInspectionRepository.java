package com.everyarrow.eventengine.plugins.foundry.domain;

import java.sql.Connection;
import java.sql.SQLException;

/** Resolves inspection metadata from the endpoint's owning surface and authorized project. */
public final class FoundryEndpointInspectionRepository {
    public String list(Connection connection, String projectId, String surfaceId, String customerId) throws SQLException {
        if (surfaceId == null || surfaceId.isBlank()) throw new IllegalArgumentException("surface_id is required");
        try (var statement = connection.prepareStatement("""
                SELECT COALESCE(jsonb_agg(jsonb_build_object(
                    'id',pe.id,'surface_id',pe.surface_id,'service_type',pe.service_type,
                    'http_method',pe.http_method,'route_path',pe.route_path,'db_function',pe.db_function,
                    'schema_name',pe.schema_name,'description',pe.description
                ) ORDER BY pe.db_function,pe.route_path,pe.id),'[]'::jsonb)
                FROM event_manager.project_endpoint pe
                JOIN event_manager.project p ON p.id=pe.project_id
                WHERE pe.project_id=?::uuid AND pe.surface_id=?::uuid
                  AND p.customer_id=?::uuid AND p.status='ACTIVE'
                """)) {
            statement.setString(1,projectId); statement.setString(2,surfaceId); statement.setString(3,customerId);
            try (var rows=statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("Endpoint list was not returned");
                return rows.getString(1);
            }
        }
    }
    public record Inspection(String endpointJson, String connectionJson, String registryJson) { }
    public Inspection load(Connection connection, String endpointId, String projectId, String customerId) throws SQLException {
        try (var statement = connection.prepareStatement("""
                SELECT jsonb_build_object(
                    'id',pe.id,'project_id',pe.project_id,'surface_id',pe.surface_id,'project_name',p.name,
                    'service_type',pe.service_type,'http_method',pe.http_method,'route_path',pe.route_path,
                    'db_function',pe.db_function,'schema_name',pe.schema_name,'description',pe.description,'created_at',pe.created_at
                ), cs.connection_properties,
                (SELECT artifact.content::text FROM event_manager.project_artifact artifact
                 WHERE artifact.project_id=pe.project_id AND artifact.surface_id=pe.surface_id
                   AND artifact.artifact_type='service_registry'
                   AND artifact.lifecycle_state='PUBLISHED'
                 ORDER BY artifact.version_number DESC LIMIT 1)
                FROM event_manager.project_endpoint pe
                JOIN event_manager.project p ON p.id=pe.project_id
                JOIN event_manager.foundry_project_profile fp ON fp.project_id=pe.project_id AND fp.surface_id=pe.surface_id
                JOIN connector.customer_server cs ON cs.id=fp.customer_server_id AND cs.customer_id=p.customer_id
                WHERE pe.id=?::uuid AND pe.project_id=?::uuid AND p.customer_id=?::uuid AND p.status='ACTIVE'
                """)) {
            statement.setString(1,endpointId);
            statement.setString(2,projectId);
            statement.setString(3,customerId);
            try(var rows=statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("Foundry endpoint not found in authorized project");
                return new Inspection(rows.getString(1),rows.getString(2),rows.getString(3));
            }
        }
    }
}
