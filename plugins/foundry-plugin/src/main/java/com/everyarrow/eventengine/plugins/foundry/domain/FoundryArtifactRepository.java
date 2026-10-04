package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.json.JsonUtils;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Append-only persistence for versioned Foundry deployment artifacts.
 *
 * <p>The database function owns JSON normalization, SHA-256 identity, project
 * locking, and version allocation. This repository keeps Java callers on that
 * one persistence contract.
 */
public final class FoundryArtifactRepository {

    public StoredArtifact store(String projectId, String artifactType, String content, String provenance)
            throws SQLException {
        return store(projectId, null, artifactType, content, provenance);
    }

    public StoredArtifact store(String projectId, String surfaceId, String artifactType, String content, String provenance)
            throws SQLException {
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            connection.setAutoCommit(false);
            try {
                StoredArtifact artifact = store(connection, projectId, surfaceId, artifactType, content, provenance);
                connection.commit();
                return artifact;
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            }
        }
    }

    public String latestContent(Connection connection, String projectId, String surfaceId, String customerId,
                                String artifactType) throws SQLException {
        requireText(surfaceId, "surfaceId");
        try (var statement = connection.prepareStatement("""
                SELECT artifact.content::text FROM event_manager.project_artifact artifact
                JOIN event_manager.project project ON project.id=artifact.project_id
                WHERE artifact.project_id=?::uuid AND artifact.surface_id=?::uuid
                  AND project.customer_id=?::uuid AND project.status='ACTIVE' AND artifact.artifact_type=?
                  AND (artifact.artifact_type NOT IN ('service_registry','postman_collection') OR artifact.lifecycle_state='PUBLISHED')
                ORDER BY artifact.version_number DESC LIMIT 1
                """)) {
            statement.setString(1,projectId); statement.setString(2,surfaceId);
            statement.setString(3,customerId); statement.setString(4,artifactType);
            try(var rows=statement.executeQuery()) { return rows.next() ? rows.getString(1) : null; }
        }
    }

    public StoredArtifact publishPostman(String projectId, String surfaceId, String customerId,
                                        String expectedRegistry, String content) throws SQLException {
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            return publishPostmanOwnedConnection(connection, projectId, surfaceId, customerId, expectedRegistry, content);
        }
    }

    StoredArtifact publishPostmanOwnedConnection(Connection connection, String projectId, String surfaceId,
            String customerId, String expectedRegistry, String content) throws SQLException {
            connection.setAutoCommit(false);
            try {
                try (var lock = connection.prepareStatement("""
                        SELECT profile.surface_id FROM event_manager.project project
                        JOIN event_manager.foundry_project_profile profile ON profile.project_id=project.id
                        WHERE project.id=?::uuid AND profile.surface_id=?::uuid
                          AND project.customer_id=?::uuid AND project.status='ACTIVE'
                        FOR UPDATE OF project, profile
                        """)) {
                    lock.setString(1,projectId); lock.setString(2,surfaceId); lock.setString(3,customerId);
                    try (var rows=lock.executeQuery()) {
                        if (!rows.next()) throw new SQLException("Surface not found in active owned project");
                    }
                }
                String current = latestContent(connection, projectId, surfaceId, customerId, "service_registry");
                if (current == null || !JsonParser.parseString(current).equals(JsonParser.parseString(expectedRegistry))) {
                    throw new SQLException("Published registry changed while generating Postman; retry the request", "40001");
                }
                StoredArtifact artifact = store(connection, projectId, surfaceId, "postman_collection", content, "POSTMAN_REGENERATION");
                markPublished(connection, projectId, surfaceId, artifact);
                connection.commit();
                return artifact;
            } catch (SQLException | RuntimeException failure) {
                try { connection.rollback(); }
                catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
                throw failure;
            }
    }

    void markPublished(Connection connection, String projectId, String surfaceId, StoredArtifact artifact) throws SQLException {
        try (var statement = connection.prepareStatement("""
                UPDATE event_manager.project_artifact
                SET lifecycle_state=CASE WHEN id=?::uuid THEN 'PUBLISHED' ELSE 'RETIRED' END,
                    updated_at=now()
                WHERE project_id=?::uuid AND surface_id=?::uuid AND artifact_type=?
                  AND (id=?::uuid OR lifecycle_state='PUBLISHED')
                """)) {
            statement.setString(1, artifact.id()); statement.setString(2, projectId);
            statement.setString(3, surfaceId); statement.setString(4, artifact.artifactType());
            statement.setString(5, artifact.id()); statement.executeUpdate();
        }
    }

    public StoredArtifact store(
            Connection connection,
            String projectId,
            String artifactType,
            String content,
            String provenance) throws SQLException {
        return store(connection, projectId, null, artifactType, content, provenance);
    }

    public StoredArtifact store(Connection connection, String projectId, String surfaceId,
                                String artifactType, String content, String provenance) throws SQLException {
        if (connection == null || connection.getAutoCommit()) {
            throw new SQLException("Foundry artifact storage requires an explicit database transaction");
        }

        JsonObject request = new JsonObject();
        request.addProperty("project_id", requireText(projectId, "projectId"));
        if (surfaceId != null) request.addProperty("surface_id", requireText(surfaceId, "surfaceId"));
        request.addProperty("artifact_type", requireText(artifactType, "artifactType"));
        request.addProperty("producer", "foundry-plugin");
        request.addProperty("provenance", requireText(provenance, "provenance"));
        request.add("metadata", new JsonObject());
        request.add("content", JsonParser.parseString(requireText(content, "content")));

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT event_manager.project_artifact_store(?::json)::text")) {
            statement.setString(1, request.toString());
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new SQLException("Foundry artifact store returned no result");
                }
                JsonObject result = JsonUtils.getGson().fromJson(resultSet.getString(1), JsonObject.class);
                return new StoredArtifact(
                        result.get("id").getAsString(),
                        result.get("project_id").getAsString(),
                        result.has("surface_id") && !result.get("surface_id").isJsonNull() ? result.get("surface_id").getAsString() : null,
                        result.get("artifact_type").getAsString(),
                        result.get("version_number").getAsInt(),
                        result.get("content_sha256").getAsString(),
                        result.get("reused").getAsBoolean());
            }
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    public record StoredArtifact(
            String id,
            String projectId,
            String surfaceId,
            String artifactType,
            int version,
            String contentSha256,
            boolean reused) {
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("project_id", projectId);
            json.addProperty("surface_id", surfaceId);
            json.addProperty("artifact_type", artifactType);
            json.addProperty("version_number", version);
            json.addProperty("content_sha256", contentSha256);
            json.addProperty("reused", reused);
            return json;
        }
    }
}
