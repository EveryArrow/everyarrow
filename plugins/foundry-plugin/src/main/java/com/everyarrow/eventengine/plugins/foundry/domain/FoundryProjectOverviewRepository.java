package com.everyarrow.eventengine.plugins.foundry.domain;

import java.sql.Connection;
import java.sql.SQLException;

/** One project row with its existing API surface profiles. */
public final class FoundryProjectOverviewRepository {
    public String list(Connection connection, String customerId, String projectId) throws SQLException {
        try (var query = connection.prepareStatement("""
                SELECT COALESCE(jsonb_agg(jsonb_build_object(
                    'id',p.id,'name',p.name,'status',p.status,'created_at',p.created_at,'updated_at',p.updated_at,
                    'endpoint_count',(SELECT count(*) FROM event_manager.project_endpoint pe WHERE pe.project_id=p.id),
                    'surfaces',COALESCE((SELECT jsonb_agg(jsonb_build_object(
                        'surface_id',fp.surface_id,'surface_name',fp.name,'description',fp.description,'project_id',fp.project_id,
                        'model_id',fp.model_id,'model_name',m.name,
                        'source_kind',CASE WHEN fp.model_id IS NULL THEN 'connection' ELSE 'model' END,
                        'status',fp.generation_status,'status_detail',fp.generation_status_detail,
                        'schema_name',fp.schema_name,'selected_tables',COALESCE(fp.selected_tables,'[]'::jsonb),
                        'customer_server_id',fp.customer_server_id,'server_name',cs.name,'server_type',ss.type,
                        'endpoint_count',(SELECT count(*) FROM event_manager.project_endpoint pe
                                          WHERE pe.project_id=p.id AND pe.surface_id=fp.surface_id),
                        'created_at',fp.created_at,'updated_at',fp.updated_at
                    ) ORDER BY lower(fp.name),fp.surface_id)
                    FROM event_manager.foundry_project_profile fp
                    LEFT JOIN connector.customer_server cs ON cs.id=fp.customer_server_id
                    LEFT JOIN connector.supported_servers ss ON ss.id=cs.supported_server_id
                    LEFT JOIN event_manager.model m ON m.id=fp.model_id
                    WHERE fp.project_id=p.id),'[]'::jsonb)
                ) ORDER BY p.created_at DESC,p.id),'[]'::jsonb)
                FROM event_manager.project p
                WHERE p.customer_id=?::uuid AND p.status='ACTIVE' AND (?::uuid IS NULL OR p.id=?::uuid)
                """)) {
            query.setString(1,customerId); query.setString(2,projectId); query.setString(3,projectId);
            try (var rows=query.executeQuery()) {
                if (!rows.next()) throw new SQLException("Project overview was not returned");
                return rows.getString(1);
            }
        }
    }
}
