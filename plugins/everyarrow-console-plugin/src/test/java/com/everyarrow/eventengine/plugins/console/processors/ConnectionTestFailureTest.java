package com.everyarrow.eventengine.plugins.console.processors;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ConnectionTestFailureTest {

    @Test
    void describesTimeoutWithoutExposingInternalExceptions() {
        ConsoleDispatchHandler.ConnectionFailure failure =
                ConsoleDispatchHandler.describeConnectionFailure(
                        new RuntimeException("Failed to test connection",
                                new SocketTimeoutException("Connect timed out")),
                        postgresServer("db.example.test", "5432"));

        assertEquals("connection_timeout", failure.code());
        assertEquals(
                "Could not reach the database at db.example.test:5432 before the connection timed out.",
                failure.message());
        assertFalse(failure.message().contains("RuntimeException"));
    }

    @Test
    void distinguishesCommonConnectionFailures() {
        assertEquals(
                "host_not_found",
                describe(new UnknownHostException("missing.example.test")).code());
        assertEquals(
                "connection_refused",
                describe(new ConnectException("Connection refused")).code());
        assertEquals(
                "authentication_failed",
                describe(new RuntimeException("password authentication failed for user demo")).code());
        assertEquals(
                "permission_denied",
                describe(new RuntimeException("permission denied for schema public")).code());
    }

    private static ConsoleDispatchHandler.ConnectionFailure describe(Throwable error) {
        return ConsoleDispatchHandler.describeConnectionFailure(
                error,
                postgresServer("db.example.test", "5432"));
    }

    private static JsonObject postgresServer(String host, String port) {
        JsonObject details = new JsonObject();
        details.addProperty("host", host);
        details.addProperty("port", port);
        JsonObject server = new JsonObject();
        server.add("connectionDetails", details);
        return server;
    }
}
