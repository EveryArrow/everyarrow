package com.everyarrow.eventengine.plugins.foundry.domain;

import java.sql.Connection;
import java.sql.SQLException;

/** Naming policy over existing project/surface metadata; no separate route catalog. */
public final class FoundryRouteNames {
    private FoundryRouteNames() { }

    public static String validateCurrent(Connection connection, String projectId, String surfaceId) throws SQLException {
        lock(connection);
        try (var query = connection.prepareStatement("""
                SELECT p.name,fp.name FROM event_manager.project p
                JOIN event_manager.foundry_project_profile fp ON fp.project_id=p.id
                WHERE p.id=?::uuid AND fp.surface_id=?::uuid AND p.status='ACTIVE' FOR SHARE OF p,fp
                """)) {
            query.setString(1, projectId);
            query.setString(2, surfaceId);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new SQLException("API surface not found.");
                String projectName = rows.getString(1), surfaceName = rows.getString(2);
                validate(connection, projectId, surfaceId, projectName, surfaceName);
                return "/" + FoundryReadableRoutes.segment(projectName) + "/" + FoundryReadableRoutes.segment(surfaceName);
            }
        }
    }

    public static void validate(Connection connection, String projectId, String surfaceId,
                                String proposedProjectName, String surfaceName) throws SQLException {
        lock(connection);
        String projectName = proposedProjectName;
        if (projectName == null) {
            try (var query = connection.prepareStatement("SELECT name FROM event_manager.project WHERE id=?::uuid AND status='ACTIVE'")) {
                query.setString(1, projectId);
                try (var rows = query.executeQuery()) {
                    if (!rows.next()) throw new SQLException("Project not found.");
                    projectName = rows.getString(1);
                }
            }
        }
        String projectSegment = FoundryReadableRoutes.segment(projectName);
        String surfaceSegment = FoundryReadableRoutes.segment(surfaceName);
        try (var query = connection.prepareStatement("""
                SELECT p.id::text,p.name,fp.surface_id::text,fp.name
                FROM event_manager.project p JOIN event_manager.foundry_project_profile fp ON fp.project_id=p.id
                WHERE p.status='ACTIVE'
                """); var rows = query.executeQuery()) {
            while (rows.next()) {
                if (!projectId.equals(rows.getString(1))) {
                    if (projectSegment.equals(normalizedExistingName(rows.getString(2)))) {
                        throw new IllegalArgumentException("Project name conflicts with an existing API route. Choose a different name.");
                    }
                } else if (!rows.getString(3).equals(surfaceId)
                        && surfaceSegment.equals(normalizedExistingName(rows.getString(4)))) {
                    throw new IllegalArgumentException("API surface name conflicts with an existing route in this project. Choose a different name.");
                }
            }
        }
    }

    private static void lock(Connection connection) throws SQLException {
        if (connection.getAutoCommit()) throw new IllegalStateException("Route names require a metadata transaction.");
        // All Foundry name reservations share this transaction lock, before project row locks.
        try (var statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(746321908113::bigint)")) {
            statement.execute();
        }
    }

    private static String normalizedExistingName(String name) {
        // Legacy names with no URL characters cannot reserve a readable namespace.
        try {
            return FoundryReadableRoutes.segment(name);
        } catch (IllegalArgumentException unrepresentableLegacyName) {
            return "";
        }
    }
}
