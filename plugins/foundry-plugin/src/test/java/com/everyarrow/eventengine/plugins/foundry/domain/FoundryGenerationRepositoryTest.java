package com.everyarrow.eventengine.plugins.foundry.domain;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FoundryGenerationRepositoryTest {
    @Test
    void artifactFailureAfterEndpointWriteRollsBackTheSharedTransaction() {
        SQLException failure = new SQLException("artifact write failed", "23514");
        AtomicInteger endpointWrites = new AtomicInteger();
        AtomicInteger rollbacks = new AtomicInteger();
        AtomicInteger commits = new AtomicInteger();
        Connection connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "setAutoCommit", "close" -> null;
                    case "getAutoCommit" -> false;
                    case "commit" -> { commits.incrementAndGet(); yield null; }
                    case "rollback" -> { rollbacks.incrementAndGet(); yield null; }
                    case "prepareStatement" -> statement((String) args[0], failure, endpointWrites);
                    default -> throw new AssertionError("Unexpected connection call: " + method.getName());
                });
        SQLException thrown = assertThrows(SQLException.class, () -> new FoundryGenerationRepository()
                .storeOwnedConnection(connection, "project", "surface", List.of(), "[]", "{}"));
        assertSame(failure, thrown);
        assertEquals(1, endpointWrites.get());
        assertEquals(1, rollbacks.get());
        assertEquals(0, commits.get());
    }

    private static PreparedStatement statement(String sql, SQLException failure, AtomicInteger endpointWrites) {
        return (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "setString", "close" -> null;
                    case "executeUpdate" -> { endpointWrites.incrementAndGet(); yield 0; }
                    case "executeQuery" -> {
                        if (sql.contains("project_artifact_store")) throw failure;
                        yield result(sql.contains("FOR UPDATE"));
                    }
                    default -> throw new AssertionError("Unexpected statement call: " + method.getName());
                });
    }

    private static ResultSet result(boolean hasRow) {
        AtomicBoolean pending = new AtomicBoolean(hasRow);
        return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(), new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "next" -> pending.getAndSet(false);
                    case "close" -> null;
                    default -> throw new AssertionError("Unexpected result call: " + method.getName());
                });
    }
}

