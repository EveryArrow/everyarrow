package com.everyarrow.eventengine.plugins.foundry.domain;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/** Removes one owned surface while preserving its project and sibling surfaces. */
public final class FoundrySurfaceDeletion {
    private FoundrySurfaceDeletion() { }

    public static void delete(Connection connection, String customerId, String projectId,
            String surfaceId, Path registry, FoundryActiveRegistryPublisher.RegistryReloader reloader) throws Exception {
        UUID.fromString(customerId); UUID.fromString(projectId); UUID.fromString(surfaceId);
        connection.setAutoCommit(false);
        try {
            try (var lock = connection.prepareStatement("""
                    SELECT fp.generation_status FROM event_manager.foundry_project_profile fp
                    JOIN event_manager.project p ON p.id=fp.project_id
                    WHERE p.customer_id=?::uuid AND p.id=?::uuid AND fp.surface_id=?::uuid
                    AND p.status='ACTIVE' FOR UPDATE OF p, fp
                    """)) {
                lock.setString(1, customerId); lock.setString(2, projectId); lock.setString(3, surfaceId);
                try (var rows = lock.executeQuery()) {
                    if (!rows.next()) throw new IllegalArgumentException("API surface not found in this project.");
                    if ("generating".equals(rows.getString(1))) {
                        throw new IllegalArgumentException("Wait for API generation to finish before deleting this surface.");
                    }
                }
            }
            for (String table : List.of("project_endpoint", "project_artifact", "foundry_project_profile")) {
                try (var statement = connection.prepareStatement("DELETE FROM event_manager." + table
                        + " WHERE project_id=?::uuid AND surface_id=?::uuid")) {
                    statement.setString(1, projectId); statement.setString(2, surfaceId);
                    statement.executeUpdate();
                }
            }
            if (registry != null && Files.isRegularFile(registry)) {
                // An empty registry unloads only this surface; the publisher restores it if commit fails.
                FoundryActiveRegistryPublisher.publish(registry, "[]", List.of(registry), reloader, connection::commit);
            } else {
                connection.commit();
            }
        } catch (Exception failure) {
            try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }
}
