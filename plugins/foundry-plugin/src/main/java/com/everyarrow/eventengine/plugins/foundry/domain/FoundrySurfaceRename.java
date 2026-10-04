package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.sql.SQLException;
import java.sql.Connection;

/** Surface name changes use the same metadata contract as Console project renames. */
public final class FoundrySurfaceRename {
    private FoundrySurfaceRename() { }
    public static JsonObject execute(JsonObject params) throws SQLException {
        try (var connection = ConnectionPool.getPostgresConnection()) {
            return execute(connection, params);
        }
    }

    static JsonObject execute(Connection connection, JsonObject params) throws SQLException {
        connection.setAutoCommit(false);
        try (var statement = connection.prepareStatement("SELECT event_manager.foundry_surface_rename(?::json)")) {
            statement.setString(1, params.toString());
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("Rename returned no result.");
                JsonObject result = JsonParser.parseString(rows.getString(1)).getAsJsonObject();
                connection.commit();
                return result;
            }
        } catch (SQLException | RuntimeException failure) {
            try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }
}
