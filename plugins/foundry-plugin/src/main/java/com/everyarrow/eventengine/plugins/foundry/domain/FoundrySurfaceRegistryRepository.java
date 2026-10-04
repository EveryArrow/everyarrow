package com.everyarrow.eventengine.plugins.foundry.domain;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Reads the published registry independently of the last generation attempt status. */
public final class FoundrySurfaceRegistryRepository {
    public record StoredRegistry(String projectId, String projectName, String surfaceId, String content) { }
    public List<StoredRegistry> activeRegistries(Connection connection) throws SQLException {
        List<StoredRegistry> registries = new ArrayList<>();
        try (var statement = connection.prepareStatement("""
                SELECT p.id::text, p.name, fp.surface_id::text, artifact.content::text
                FROM event_manager.project p
                JOIN event_manager.foundry_project_profile fp ON fp.project_id=p.id
                JOIN LATERAL (
                    SELECT content FROM event_manager.project_artifact
                    WHERE project_id=p.id AND surface_id=fp.surface_id AND artifact_type='service_registry'
                      AND lifecycle_state='PUBLISHED'
                    ORDER BY version_number DESC LIMIT 1
                ) artifact ON true
                WHERE p.status='ACTIVE'
                ORDER BY p.id, fp.surface_id
                """); var rows = statement.executeQuery()) {
            while (rows.next()) registries.add(new StoredRegistry(rows.getString(1),rows.getString(2),rows.getString(3),rows.getString(4)));
        }
        return List.copyOf(registries);
    }
}
