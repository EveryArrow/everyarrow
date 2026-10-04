package com.everyarrow.eventengine.plugins.foundry.domain;

import java.sql.Connection;
import java.sql.SQLException;

/** Persists generation state for exactly one surface within its parent project. */
public final class FoundrySurfaceStatusRepository {
    public void setStatus(Connection connection, String projectId, String surfaceId, String status, String detail) throws SQLException {
        try (var statement = connection.prepareStatement("""
                UPDATE event_manager.foundry_project_profile
                SET generation_status=?, generation_status_detail=?, updated_at=now()
                WHERE project_id=?::uuid AND surface_id=?::uuid
                """)) {
            statement.setString(1, status);
            statement.setString(2, detail);
            statement.setString(3, projectId);
            statement.setString(4, surfaceId);
            requireOneSurface(statement.executeUpdate());
        }
    }

    public void setProgress(Connection connection, String projectId, String surfaceId, String detail) throws SQLException {
        try (var statement = connection.prepareStatement("""
                UPDATE event_manager.foundry_project_profile
                SET generation_status_detail=?, updated_at=now()
                WHERE project_id=?::uuid AND surface_id=?::uuid
                """)) {
            statement.setString(1, detail);
            statement.setString(2, projectId);
            statement.setString(3, surfaceId);
            requireOneSurface(statement.executeUpdate());
        }
    }

    private static void requireOneSurface(int count) throws SQLException {
        if (count != 1) throw new SQLException("Surface not found in project for generation status update");
    }
}
