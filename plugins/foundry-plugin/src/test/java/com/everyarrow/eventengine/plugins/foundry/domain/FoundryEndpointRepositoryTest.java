package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FoundryEndpointRepositoryTest {
    @Test
    void rollsBackAndPreservesTheOriginalFailureEvenWhenRollbackFails() {
        SQLException original = new SQLException("storage failed", "23514");
        SQLException rollback = new SQLException("rollback failed");
        List<String> calls = new ArrayList<>();
        Connection connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                    calls.add(method.getName());
                    return switch (method.getName()) {
                        case "setAutoCommit" -> null;
                        case "getAutoCommit" -> false;
                        case "prepareStatement" -> throw original;
                        case "rollback" -> throw rollback;
                        default -> throw new AssertionError("Unexpected connection call: " + method.getName());
                    };
                });
        SQLException thrown = assertThrows(SQLException.class,
                () -> new FoundryGenerationRepository().storeOwnedConnection(connection, "project", "surface", List.of(), "[]", "{}"));
        assertSame(original, thrown);
        assertSame(rollback, thrown.getSuppressed()[0]);
        assertEquals(List.of("setAutoCommit", "getAutoCommit", "prepareStatement", "rollback"), calls);
    }

    @Test
    void rejectsDuplicateIdentitiesBeforeAnyDatabaseWrite() {
        Connection connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getAutoCommit")) return false;
                    throw new AssertionError("Unexpected database call: " + method.getName());
                });
        var endpoint = new DbDiscoveredService("db", "sales", "orders", "service.orders", "GET", "/orders",
                "", "", "json", null);
        assertThrows(IllegalArgumentException.class,
                () -> new FoundryEndpointRepository().replace(connection, "project", "surface", List.of(endpoint, endpoint)));
    }
}

