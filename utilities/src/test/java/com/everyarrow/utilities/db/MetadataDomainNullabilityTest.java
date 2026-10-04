/*
 * Copyright (c) 2026 EveryArrow, Inc.
 * Licensed under the Apache License, Version 2.0.
 */
package com.everyarrow.utilities.db;

import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetadataDomainNullabilityTest {
    @Test
    void informationSchemaPreservesDomainNormalizationAndRequiredInputMetadata() throws Exception {
        var metadata = MetadataUtils.getTableMetadata(connection("NO"), "public", "sample");

        assertEquals("boolean", metadata.getColumnTypes().get("enabled"));
        assertEquals("boolean", metadata.getColumnsByName().get("enabled").getTypeName());
        assertEquals(Boolean.FALSE, metadata.getColumnsByName().get("enabled").getNullable());
        assertEquals(java.util.List.of("enabled"), metadata.getRequiredInsertColumns());
    }

    @Test
    void unknownInformationSchemaNullabilityKeepsTheJdbcValue() throws Exception {
        var metadata = MetadataUtils.getTableMetadata(connection(""), "public", "sample");

        assertEquals("boolean", metadata.getColumnTypes().get("enabled"));
        assertEquals(Boolean.TRUE, metadata.getColumnsByName().get("enabled").getNullable());
        assertTrue(metadata.getRequiredInsertColumns().isEmpty());
    }

    private Connection connection(String nullable) {
        ResultSet jdbcColumns = row(Map.of(
                "COLUMN_NAME", "enabled", "TYPE_NAME", "Flag", "IS_NULLABLE", "YES"));
        ResultSet schemaColumns = row(Map.of(
                "column_name", "enabled", "data_type", "boolean", "domain_name", "Flag",
                "is_nullable", nullable, "is_generated", "NEVER", "is_identity", "NO"));
        DatabaseMetaData metadata = proxy(DatabaseMetaData.class, (instance, method, args) -> switch (method.getName()) {
            case "getColumns" -> jdbcColumns;
            case "getPrimaryKeys" -> row(Map.of());
            default -> throw new UnsupportedOperationException(method.getName());
        });
        PreparedStatement statement = proxy(PreparedStatement.class, (instance, method, args) -> switch (method.getName()) {
            case "executeQuery" -> schemaColumns;
            case "setString", "close" -> null;
            default -> throw new UnsupportedOperationException(method.getName());
        });
        return proxy(Connection.class, (instance, method, args) -> switch (method.getName()) {
            case "getMetaData" -> metadata;
            case "prepareStatement" -> {
                String sql = (String) args[0];
                assertTrue(sql.contains("data_type") && sql.contains("domain_name") && sql.contains("is_nullable"));
                yield statement;
            }
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private ResultSet row(Map<String, String> values) {
        AtomicBoolean visited = new AtomicBoolean();
        return proxy(ResultSet.class, (instance, method, args) -> switch (method.getName()) {
            case "next" -> !values.isEmpty() && !visited.getAndSet(true);
            case "getString" -> values.get((String) args[0]);
            case "close" -> null;
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
