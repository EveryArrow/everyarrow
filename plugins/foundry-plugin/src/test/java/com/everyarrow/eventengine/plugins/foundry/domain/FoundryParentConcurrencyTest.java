package com.everyarrow.eventengine.plugins.foundry.domain;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Two actual PostgreSQL transactions; no mocked locking or timing-only success assertion. */
class FoundryParentConcurrencyTest {
    @TempDir Path output;

    @ParameterizedTest
    @CsvSource({"insert,true", "update,true", "update_list,true", "upsert,true",
            "insert,false", "update,false", "update_list,false", "upsert,false"})
    void serializesParentDeletionAndChildWrite(String action, boolean deleteFirst) throws Exception {
        String url = System.getenv("FOUNDRY_TEST_JDBC_URL");
        assumeTrue(url != null && !url.isBlank(), "Requires approved disposable PostgreSQL");
        var properties = new Properties();
        properties.setProperty("user", System.getenv("FOUNDRY_TEST_DB_USER"));
        properties.setProperty("password", System.getenv("FOUNDRY_TEST_DB_PASSWORD"));
        String schema = "foundry_race_" + UUID.randomUUID().toString().replace("-", "");
        try (var first = DriverManager.getConnection(url, properties);
             var second = DriverManager.getConnection(url, properties)) {
            try {
                execute(first, "CREATE SCHEMA " + schema);
                execute(first, "SET search_path TO " + schema + ",public");
                execute(second, "SET search_path TO " + schema + ",public");
                execute(first, "CREATE TABLE parent (id integer PRIMARY KEY, gone boolean NOT NULL, gone_at timestamp)");
                execute(first, "CREATE TABLE child (id integer PRIMARY KEY, parent_id integer REFERENCES parent(id))");
                execute(first, "INSERT INTO parent VALUES (1,false,NULL),(2,false,NULL)");
                execute(first, "INSERT INTO child VALUES (1,2)");
                var policy = new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at");
                FoundrySqlFunctionGenerator.generateConfiguredTables(first, schema, List.of("parent", "child"), output,
                        Map.of("parent", new FoundryTableConfiguration.TableOptions(List.of("delete"), policy),
                                "child", new FoundryTableConfiguration.TableOptions(List.of(action), null)));
                execute(second, "SET statement_timeout='8s'");
                int waitingPid = integer(second, "SELECT pg_backend_pid()");
                first.setAutoCommit(false);
                second.setAutoCommit(false);
                String write = switch (action) {
                    case "insert" -> "SELECT child_insert('{\"id\":2,\"parent_id\":1}'::json)";
                    case "update_list" -> "SELECT child_update_list('{\"ids\":[1],\"changes\":{\"parent_id\":1}}'::json)";
                    default -> "SELECT child_" + action + "('{\"id\":1,\"parent_id\":1}'::json)";
                };
                String delete = "SELECT parent_delete('{\"id\":1}'::json)";
                execute(first, deleteFirst ? delete : write);
                try (var worker = Executors.newSingleThreadExecutor()) {
                    var pending = worker.submit(() -> sqlState(second, deleteFirst ? write : delete));
                    awaitBlocked(first, waitingPid);
                    first.commit();
                    assertEquals("23503", pending.get(10, TimeUnit.SECONDS));
                }
                second.rollback();
                assertEquals(deleteFirst ? 0 : 1, integer(first, "SELECT count(*) FROM child WHERE parent_id=1"));
                assertEquals(deleteFirst ? 1 : 0, integer(first, "SELECT count(*) FROM parent WHERE id=1 AND gone"));
            } finally {
                first.rollback();
                second.rollback();
                first.setAutoCommit(true);
                execute(first, "DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    private static void awaitBlocked(Connection observer, int pid) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (integer(observer, "SELECT cardinality(pg_blocking_pids(" + pid + "))") > 0) return;
            Thread.sleep(20);
        }
        fail("Second transaction did not wait on the first transaction's lock");
    }

    private static String sqlState(Connection connection, String sql) {
        try { execute(connection, sql); return "success"; }
        catch (SQLException failure) { return failure.getSQLState(); }
    }
    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }
    private static int integer(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            assertTrue(rows.next()); return rows.getInt(1);
        }
    }
}
