package com.everyarrow.eventengine.plugins.foundry.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FoundryGenerationCleanupTest {
    @TempDir Path output;

    @Test
    void rollbackFailureDoesNotReplaceTheCauseOrEnableAutoCommit() {
        SQLException original = new SQLException("commit failed", "08006");
        SQLException rollback = new SQLException("rollback failed", "08006");
        List<String> calls = new ArrayList<>();
        Connection connection = connection(calls, original, rollback, null);

        SQLException thrown = assertThrows(SQLException.class, () -> generate(connection));

        assertSame(original, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(rollback, thrown.getSuppressed()[0]);
        assertEquals(List.of("getAutoCommit", "setAutoCommit:false", "commit", "rollback"), calls);
    }

    @Test
    void resetFailureAfterRollbackIsSuppressedOnTheOriginalCause() {
        SQLException original = new SQLException("commit failed", "40001");
        SQLException reset = new SQLException("reset failed", "08006");
        List<String> calls = new ArrayList<>();

        SQLException thrown = assertThrows(SQLException.class,
                () -> generate(connection(calls, original, null, reset)));

        assertSame(original, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(reset, thrown.getSuppressed()[0]);
        assertEquals(List.of("getAutoCommit", "setAutoCommit:false", "commit", "rollback", "setAutoCommit:true"), calls);
    }

    @Test
    void resetFailureAfterSuccessfulCommitIsReported() {
        SQLException reset = new SQLException("reset failed", "08006");
        List<String> calls = new ArrayList<>();

        assertSame(reset, assertThrows(SQLException.class,
                () -> generate(connection(calls, null, null, reset))));
        assertEquals(List.of("getAutoCommit", "setAutoCommit:false", "commit", "setAutoCommit:true"), calls);
    }

    private void generate(Connection connection) throws Exception {
        FoundrySqlFunctionGenerator.generateForTables(connection, "public", List.of(), output, Map.of());
    }

    private static Connection connection(List<String> calls, SQLException commitFailure,
                                         SQLException rollbackFailure, SQLException resetFailure) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                    calls.add(method.getName().equals("setAutoCommit")
                            ? "setAutoCommit:" + args[0] : method.getName());
                    switch (method.getName()) {
                        case "getAutoCommit": return true;
                        case "setAutoCommit":
                            if (Boolean.TRUE.equals(args[0]) && resetFailure != null) throw resetFailure;
                            return null;
                        case "commit":
                            if (commitFailure != null) throw commitFailure;
                            return null;
                        case "rollback":
                            if (rollbackFailure != null) throw rollbackFailure;
                            return null;
                        default: throw new AssertionError("Unexpected call: " + method.getName());
                    }
                });
    }
}
