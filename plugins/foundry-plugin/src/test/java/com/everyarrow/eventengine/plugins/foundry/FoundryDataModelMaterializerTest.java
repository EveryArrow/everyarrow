package com.everyarrow.eventengine.plugins.foundry;

import com.everyarrow.eventengine.plugins.foundry.domain.FoundryDataModelMaterializer;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoundryDataModelMaterializerTest {
    @Test
    void acceptsPostgresSafeIdentifiers() {
        assertTrue(FoundryDataModelMaterializer.isValidIdentifier("e_com_demo"));
        assertTrue(FoundryDataModelMaterializer.isValidIdentifier("_private2"));
    }

    @Test
    void rejectsUnsafeOrTruncatedIdentifiers() {
        assertFalse(FoundryDataModelMaterializer.isValidIdentifier("e-com-demo"));
        assertFalse(FoundryDataModelMaterializer.isValidIdentifier("2demo"));
        assertFalse(FoundryDataModelMaterializer.isValidIdentifier("schema_" + "a".repeat(57)));
    }

    @Test
    void acceptsSafeColumnDefaults() {
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("gen_random_uuid()"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("now()"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("false"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("42"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("'safe '' value'"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("'{}'::jsonb"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("'[]'::json"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("statement_timestamp()"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("ARRAY[0,1,2,3,4,5,6]"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression(
                "ARRAY['dine_in']::service_mode[]"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("pg_current_xact_id()"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression(
                "current_setting('application_name', true)"));
        assertTrue(FoundryDataModelMaterializer.isValidDefaultExpression("inet_client_addr()"));
    }

    @Test
    void rejectsExecutableColumnDefaults() {
        assertFalse(FoundryDataModelMaterializer.isValidDefaultExpression("nextval('unsafe')"));
        assertFalse(FoundryDataModelMaterializer.isValidDefaultExpression("now(); DROP TABLE users"));
        assertFalse(FoundryDataModelMaterializer.isValidDefaultExpression("'{}'::regclass"));
        assertFalse(FoundryDataModelMaterializer.isValidDefaultExpression("current_setting('x'); SELECT 1"));
    }

    @Test
    void rewritesCustomEnumArrayCastsToTheMaterializedArrayType() {
        assertEquals(
                "ARRAY['dine_in']::text[]",
                FoundryDataModelMaterializer.normalizeDefaultExpression(
                        "ARRAY['dine_in']::service_mode[]", "service_mode[]"));
    }

    @Test
    void correlationMigrationUsesNullableUuidAndIndexedCanonicalColumn() throws Exception {
        var sql = FoundryDataModelMaterializer.correlationMigrationSql("generated", "order");

        assertEquals(
                "ALTER TABLE \"generated\".\"order\" ADD COLUMN IF NOT EXISTS \"perch_execution_id\" uuid",
                sql.get(0));
        assertEquals(
                "CREATE INDEX IF NOT EXISTS \"idx_order_perch_execution_id\""
                        + " ON \"generated\".\"order\" (\"perch_execution_id\")",
                sql.get(1));
    }

    @Test
    void longCorrelationIndexNamesRemainDeterministicAndPostgresSafe() throws Exception {
        String tableName = "table_" + "a".repeat(57);
        String first = FoundryDataModelMaterializer.correlationIndexName(tableName);
        String second = FoundryDataModelMaterializer.correlationIndexName(tableName);

        assertEquals(first, second);
        assertTrue(first.length() <= 63);
    }

    @Test
    void rejectsReservedCorrelationColumnBeforeExecutingDdl() {
        Connection connection = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    throw new AssertionError("DDL connection must not be touched during model preflight");
                });
        var model = JsonParser.parseString("""
                {
                  "tables": [{
                    "name": "orders",
                    "columns": [
                      {"name": "id", "type": "uuid"},
                      {"name": "perch_execution_id", "type": "uuid"}
                    ]
                  }]
                }
                """).getAsJsonObject();

        assertThrows(
                SQLException.class,
                () -> FoundryDataModelMaterializer.materialize(connection, "generated", model));
    }

    @Test
    void validatesEveryDefaultBeforeExecutingDdl() {
        Connection connection = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    throw new AssertionError("DDL connection must not be touched during model preflight");
                });
        var model = JsonParser.parseString("""
                {
                  "tables": [
                    {
                      "name": "valid_table",
                      "columns": [{"name": "id", "type": "uuid"}]
                    },
                    {
                      "name": "invalid_table",
                      "columns": [{
                        "name": "payload",
                        "type": "jsonb",
                        "default_expression": "'{}'::regclass"
                      }]
                    }
                  ]
                }
                """).getAsJsonObject();

        assertThrows(
                SQLException.class,
                () -> FoundryDataModelMaterializer.materialize(connection, "generated", model));
    }
}
