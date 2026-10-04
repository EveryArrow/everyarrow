package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.SimpleConnection;
import com.everyarrow.utilities.environment.Environment;

import java.sql.Connection;
import java.sql.SQLException;

public final class FoundryDatabaseConnections {
    private static final String ALLOW_PLAINTEXT_DB = "EA_ALLOW_PLAINTEXT_DB";

    private FoundryDatabaseConnections() {
    }

    /** Identity of the connected PostgreSQL endpoint, independent of saved connection names or credentials. */
    public record DatabaseIdentity(String serverAddress, int serverPort, String database) { }

    public static DatabaseIdentity identify(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT inet_server_addr()::text, inet_server_port(), current_database()")) {
            if (!rows.next()) throw new SQLException("Database identity was not returned.");
            String address = rows.getString(1);
            int port = rows.getInt(2);
            String database = rows.getString(3);
            if (address == null || address.isBlank() || port <= 0 || database == null || database.isBlank()) {
                throw new SQLException("Cannot identify the connected PostgreSQL endpoint.");
            }
            return new DatabaseIdentity(address, port, database);
        }
    }

    public static Connection openPostgres(
            String host,
            int port,
            String database,
            String user,
            String password
    ) throws SQLException {
        boolean allowRemotePlaintext = Boolean.parseBoolean(
                Environment.getInstance().get(ALLOW_PLAINTEXT_DB, "false"));
        return SimpleConnection.getConnection(
                host,
                port,
                database,
                user,
                password,
                false,
                allowRemotePlaintext);
    }
}
