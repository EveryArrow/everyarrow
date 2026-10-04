package com.everyarrow.utilities.db;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PrimaryKeyMetadataOrderTest {
    @Test
    void preservesDeclaredKeySequenceRegardlessOfMetadataRowOrder() throws SQLException {
        assertEquals(List.of("tenant", "id"), MetadataUtils.readPrimaryKeys(rows(
                new Key("id", 2), new Key("tenant", 1))));
        assertEquals(List.of("tenant", "id"), MetadataUtils.readPrimaryKeys(rows(
                new Key("tenant", 1), new Key("id", 2))));
        assertEquals(List.of(), MetadataUtils.readPrimaryKeys(rows()));
    }

    @Test
    void rejectsIncompleteOrAmbiguousKeyMetadata() {
        assertThrows(SQLException.class, () -> MetadataUtils.readPrimaryKeys(rows(new Key("id", 2))));
        assertThrows(SQLException.class, () -> MetadataUtils.readPrimaryKeys(rows(new Key("id", 0))));
        assertThrows(SQLException.class, () -> MetadataUtils.readPrimaryKeys(rows(new Key("id", 1), new Key("tenant", 1))));
        assertThrows(SQLException.class, () -> MetadataUtils.readPrimaryKeys(rows(new Key("id", 1), new Key("id", 2))));
    }

    private record Key(String name, int sequence) { }

    private static ResultSet rows(Key... values) {
        AtomicInteger index = new AtomicInteger(-1);
        return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(), new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "next" -> index.incrementAndGet() < values.length;
                    case "getShort" -> (short) values[index.get()].sequence();
                    case "getString" -> values[index.get()].name();
                    default -> throw new AssertionError("Unexpected metadata call: " + method.getName());
                });
    }
}
