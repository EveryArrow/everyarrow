package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.MetadataUtils;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonNull;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Real generated PostgreSQL functions; opt-in, transaction-scoped disposable fixtures. */
class FoundryPostgresFailureTest {
    @Test
    void generatedFunctionsCannotElevateTheRuntimeDatabaseRole() throws Exception {
        String role = "foundry_reader_" + UUID.randomUUID().toString().replace("-", "");
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE ROLE " + role);
            statement.execute("GRANT USAGE ON SCHEMA " + schema + " TO " + role);
            statement.execute("GRANT SELECT ON " + schema + ".items TO " + role);
            try (var rows = statement.executeQuery("SELECT bool_or(prosecdef) FROM pg_proc WHERE pronamespace='" + schema + "'::regnamespace")) {
                assertTrue(rows.next());
                assertFalse(rows.getBoolean(1));
            }
            statement.execute("SET LOCAL ROLE " + role);
        }
        try {
            assertEquals(2, call("count", "{}").getAsJsonObject().get("count").getAsInt());
            assertDatabaseError("insert", "{\"id\":3,\"parent_id\":1,\"enabled\":true,\"label\":\"denied\"}",
                    "42501", "permission denied");
        } finally {
            try (var statement = connection.createStatement()) { statement.execute("RESET ROLE"); }
        }
    }
    @Test
    void foreignKeyNamesDoNotCollideWithPageControls() throws Exception {
        try (var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE page_parent(page integer, page_size integer, PRIMARY KEY(page,page_size))");
            sql.execute("CREATE TABLE page_child(id integer PRIMARY KEY,page integer,page_size integer,FOREIGN KEY(page,page_size) REFERENCES page_parent(page,page_size))");
            sql.execute("INSERT INTO page_parent VALUES(7,9); INSERT INTO page_child VALUES(1,7,9),(2,7,9)");
        }
        var schemas = FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("page_child"), output,
                Map.of("page_child", new FoundryTableConfiguration.TableOptions(List.of("select_by_fk"), null)));
        var result = callForTable("page_child", "select_by_page_page_size",
                "{\"filter.page\":7,\"filter.page_size\":9,\"page\":2,\"page_size\":1}").getAsJsonObject();
        assertEquals(2, result.getAsJsonArray("data").get(0).getAsJsonObject().get("id").getAsInt());
        assertEquals(2, result.getAsJsonObject("pagination").get("total_items").getAsInt());
        var contract = schemas.get(schema + ".page_child_select_by_page_page_size");
        assertEquals(JsonParser.parseString("[\"filter.page\",\"filter.page_size\"]"), contract.get("required"));
        assertEquals(4, contract.getAsJsonObject("properties").size());
    }
    @Test
    void defaultGenerationDoesNotInventDeletionPolicy() throws Exception {
        var schemas = FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("items"), output, Map.of());
        assertTrue(schemas.containsKey(schema + ".items_insert"));
        assertTrue(schemas.containsKey(schema + ".items_select_all_with_filters"));
        assertFalse(schemas.containsKey(schema + ".items_delete"));
        assertFalse(schemas.containsKey(schema + ".items_hard_delete"));
    }
    @Test
    void selectManyUsesCompleteActiveKeysAndReportsMissingKeys() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE list_read (id integer, part integer, label text, gone boolean NOT NULL, gone_at timestamp, PRIMARY KEY(id,part))");
            statement.execute("INSERT INTO list_read VALUES (1,1,'active',false,NULL),(1,2,'sibling',false,NULL),(1,3,'deleted',true,now())");
            statement.execute("CREATE FUNCTION list_read_select_many(params JSON) RETURNS JSON AS $$ SELECT '[]'::json $$ LANGUAGE sql");
        }
        var options = new FoundryTableConfiguration.TableOptions(List.of("select_many"),
                new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at"));
        var schemas = FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("list_read"), output,
                Map.of("list_read", options));
        assertEquals("object", schemas.get(schema + ".list_read_select_many").getAsJsonObject("properties")
                .getAsJsonObject("ids").getAsJsonObject("items").get("type").getAsString());
        var result = callForTable("list_read", "select_many",
                "{\"ids\":[{\"id\":1,\"part\":2},{\"id\":1,\"part\":3},{\"id\":9,\"part\":1},{\"id\":1,\"part\":1}]}").getAsJsonObject();
        assertEquals(4, result.get("requestedCount").getAsInt());
        assertEquals(2, result.get("matchedCount").getAsInt());
        assertEquals("sibling", result.getAsJsonArray("rows").get(0).getAsJsonObject().get("label").getAsString());
        assertEquals(JsonParser.parseString("[{\"id\":1,\"part\":3},{\"id\":9,\"part\":1}]"), result.get("unmatchedKeys"));
        assertDatabaseError("list_read", "select_many", "{\"ids\":[]}", "22023", "between 1 and 10000");
        assertDatabaseError("items", "select_many", "{\"ids\":[]}", "22023", "between 1 and 10000");
        assertDatabaseError("list_read", "select_many", "{\"ids\":[{\"id\":1}]}", "22023", "primary-key");
        assertDatabaseError("list_read", "select_many", "{\"ids\":[{\"id\":1,\"part\":1},{\"id\":\"1\",\"part\":1}]}", "22023", "Duplicate");
        var single = call("select_many", "{\"ids\":[1,99]}").getAsJsonObject();
        assertEquals(1, single.get("matchedCount").getAsInt());
        assertEquals(JsonParser.parseString("[{\"id\":99}]"), single.get("unmatchedKeys"));
    }
    @Test
    void foreignKeyReadsUseCompleteRelationshipAndExcludeSoftDeletedRows() throws Exception {
        try (var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE fk_parent (tenant integer, code integer, PRIMARY KEY(tenant,code))");
            sql.execute("INSERT INTO fk_parent VALUES (1,7),(2,7)");
            sql.execute("CREATE TABLE fk_child (id integer PRIMARY KEY, tenant integer, code integer, gone boolean NOT NULL, gone_at timestamp, FOREIGN KEY(tenant,code) REFERENCES fk_parent(tenant,code))");
            sql.execute("INSERT INTO fk_child VALUES (1,1,7,false,NULL),(2,2,7,false,NULL),(3,1,7,true,now())");
        }
        var options = new FoundryTableConfiguration.TableOptions(List.of("select_by_fk", "count_by_fk"),
                new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at"));
        var schemas = FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema,
                List.of("fk_child"), output, Map.of("fk_child", options));
        for (String action : List.of("select_by_tenant_code", "count_by_tenant_code")) {
            String prefix = action.startsWith("select") ? "filter." : "";
            assertEquals(JsonParser.parseString("[\"" + prefix + "tenant\",\"" + prefix + "code\"]"),
                    schemas.get(schema + ".fk_child_" + action).get("required"));
            assertDatabaseError("fk_child", action, "{\"" + prefix + "tenant\":1}", "22023", "required");
            assertDatabaseError("fk_child", action, "{\"" + prefix + "tenant\":1,\"" + prefix + "code\":null}", "22023", "required");
            assertDatabaseError("fk_child", action, "{\"" + prefix + "tenant\":1,\"" + prefix + "code\":\"invalid\"}", "22P02", "integer");
        }
        assertFalse(schemas.containsKey(schema + ".fk_child_select_by_code"));
        try (var sql = connection.createStatement()) {
            sql.execute("CREATE FUNCTION fk_child_select_by_code(params JSON) RETURNS JSON LANGUAGE SQL AS $$ SELECT params $$");
            sql.execute("CREATE FUNCTION fk_child_count_by_code(params JSON) RETURNS JSON LANGUAGE SQL AS $$ SELECT params $$");
        }
        var services = FoundryDbScanner.scanGeneratedFunctions(connection, "test", List.of(schema), false, schemas);
        assertEquals(2, services.size());
        assertTrue(services.stream().allMatch(service -> service.function().endsWith("_tenant_code")));
        var registryFile = output.resolve("composite-registry.json");
        var postmanFile = output.resolve("composite-postman.json");
        FoundryJsonServiceRegistryWriter.write(registryFile, services, schemas);
        FoundryPostmanCollectionGenerator.writeCollection(services, postmanFile, schemas);
        var registry = JsonParser.parseString(Files.readString(registryFile)).getAsJsonArray();
        assertEquals(2, registry.size());
        for (var entry : registry) {
            var contract = entry.getAsJsonObject();
            assertEquals("GET", contract.get("httpMethod").getAsString());
            assertEquals(JsonParser.parseString(contract.get("function").getAsString().contains("select_by_")
                            ? "[\"filter.tenant\",\"filter.code\"]" : "[\"tenant\",\"code\"]"),
                    contract.getAsJsonObject(FoundryRequestSchemas.REGISTRY_PROPERTY).get("required"));
        }
        var items = JsonParser.parseString(Files.readString(postmanFile)).getAsJsonObject().getAsJsonArray("item");
        assertEquals(2, items.size());
        for (var item : items) {
            var request = item.getAsJsonObject().getAsJsonObject("request");
            assertEquals("GET", request.get("method").getAsString());
            assertFalse(request.has("body"));
            var query = request.getAsJsonObject("url").getAsJsonArray("query");
            boolean paged = item.getAsJsonObject().get("name").getAsString().contains("select_by_");
            assertEquals(paged ? 4 : 2, query.size());
            var queryKeys = new java.util.HashSet<String>();
            for (var parameter : query) {
                String key = parameter.getAsJsonObject().get("key").getAsString();
                queryKeys.add(key);
                if (!key.equals("page") && !key.equals("page_size")) {
                    assertFalse(parameter.getAsJsonObject().has("disabled")
                            && parameter.getAsJsonObject().get("disabled").getAsBoolean());
                }
            }
            assertEquals(paged ? java.util.Set.of("filter.tenant", "filter.code", "page", "page_size")
                    : java.util.Set.of("tenant", "code"), queryKeys);
        }

        var rows = callForTable("fk_child", "select_by_tenant_code", "{\"filter.tenant\":1,\"filter.code\":7}").getAsJsonObject().getAsJsonArray("data");
        assertEquals(1,rows.size());
        assertEquals(1,rows.get(0).getAsJsonObject().get("id").getAsInt());
        assertEquals(1,callForTable("fk_child", "count_by_tenant_code", "{\"tenant\":1,\"code\":7}")
                .getAsJsonObject().get("count").getAsInt());
        assertEquals(JsonParser.parseString("[]"),
                callForTable("fk_child", "select_by_tenant_code", "{\"filter.tenant\":99,\"filter.code\":7}").getAsJsonObject().get("data"));
        assertEquals(0, callForTable("fk_child", "count_by_tenant_code", "{\"tenant\":99,\"code\":7}")
                .getAsJsonObject().get("count").getAsInt());
        try (var sql = connection.createStatement()) {
            sql.execute("INSERT INTO fk_child VALUES (4,1,7,false,NULL),(5,1,7,false,NULL)");
        }
        var page = callForTable("fk_child", "select_by_tenant_code", "{\"filter.tenant\":1,\"filter.code\":7,\"page\":2,\"page_size\":2}").getAsJsonObject();
        assertEquals(1, page.getAsJsonArray("data").size());
        assertEquals(5, page.getAsJsonArray("data").get(0).getAsJsonObject().get("id").getAsInt());
        assertEquals(3, page.getAsJsonObject("pagination").get("total_items").getAsInt());
        assertEquals(2, page.getAsJsonObject("pagination").get("total_pages").getAsInt());
        assertFalse(page.getAsJsonObject("pagination").get("has_next").getAsBoolean());
        assertDatabaseError("fk_child", "select_by_tenant_code", "{\"filter.tenant\":1,\"filter.code\":7,\"page_size\":201}", "22023", "200");
        assertDatabaseError("fk_child", "select_by_tenant_code", "{\"filter.tenant\":1,\"filter.code\":7,\"page\":0}", "22023", "positive");
        assertEquals(200, schemas.get(schema + ".fk_child_select_by_tenant_code").getAsJsonObject("properties").getAsJsonObject("page_size").get("maximum").getAsInt());
        try (var sql = connection.createStatement()) {
            sql.execute("UPDATE fk_child SET gone=true,gone_at=now() WHERE tenant=1");
        }
        assertEquals(JsonParser.parseString("[]"),
                callForTable("fk_child", "select_by_tenant_code", "{\"filter.tenant\":1,\"filter.code\":7}").getAsJsonObject().get("data"));
        assertEquals(JsonParser.parseString("[]"), call("select_by_parent_id", "{\"filter.parent_id\":99}").getAsJsonObject().get("data"));

    }

    @TempDir
    Path output;

    private Connection connection;
    private String schema;
    private Map<String, JsonObject> generatedSchemas;

    @BeforeEach
    void generateFunctionsInDisposableSchema() throws Exception {
        String url = System.getenv("FOUNDRY_TEST_JDBC_URL");
        assumeTrue(url != null && !url.isBlank(), "Set FOUNDRY_TEST_JDBC_URL only for an approved test database");
        Properties properties = new Properties();
        copyEnvironmentProperty(properties, "user", "FOUNDRY_TEST_DB_USER");
        copyEnvironmentProperty(properties, "password", "FOUNDRY_TEST_DB_PASSWORD");
        connection = DriverManager.getConnection(url, properties);
        connection.setAutoCommit(false);
        schema = "foundry_test_" + UUID.randomUUID().toString().replace("-", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA " + schema);
            statement.execute("SET LOCAL search_path TO " + schema + ", public");
            statement.execute("CREATE TABLE parents (id integer PRIMARY KEY)");
            statement.execute("INSERT INTO parents VALUES (1)");
            statement.execute("""
                    CREATE TABLE items (
                        id integer PRIMARY KEY,
                        parent_id integer REFERENCES parents(id),
                        enabled boolean NOT NULL,
                        label text,
                        CONSTRAINT positive_item_id CHECK (id > 0)
                    )
                    """);
            statement.execute("INSERT INTO items VALUES (1, 1, true, 'first'), (2, 1, false, 'second')");
            statement.execute("""
                    CREATE TABLE keyed_items (
                        id integer,
                        variant integer,
                        label text,
                        required_value text NOT NULL,
                        derived text GENERATED ALWAYS AS (upper(label)) STORED,
                        PRIMARY KEY (id, variant)
                    )
                    """);
            statement.execute("INSERT INTO keyed_items (id, variant, label, required_value) "
                    + "VALUES (1, 1, 'first', 'keep'), (1, 2, 'sibling', 'keep')");
        }
        generatedSchemas = new LinkedHashMap<>(FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("items"), output,
                Map.of("items", List.of("insert", "update", "update_list", "upsert",
                        "select_one", "select_many", "select_all", "select_by_fk",
                        "count", "count_by_fk", "exists"))));
        FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("keyed_items"), output,
                Map.of("keyed_items", List.of("update", "select_one")));
        // Exercise each mode's SQL in this transaction; a single generation cannot select both.
        generatedSchemas.putAll(FoundrySqlFunctionGenerator.generateForTables(connection, schema,
                List.of("items"), output.resolve("hard-delete"), Map.of("items", List.of("hard_delete"))));
        FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("keyed_items"),
                output.resolve("hard-delete"), Map.of("keyed_items", List.of("hard_delete")));
    }

    @Test
    void unconfiguredSoftDeleteFailsWithoutCreatingADeleteFunctionOrRemovingRows() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> FoundrySqlFunctionGenerator.generateForTables(
                connection, schema, List.of("items"), output.resolve("unconfigured-delete"),
                Map.of("items", List.of("delete"))));
        try (var statement = connection.prepareStatement(
                "SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace "
                        + "WHERE n.nspname = ? AND p.proname = 'items_delete'")) {
            statement.setString(1, schema);
            try (var rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
        }
        assertEquals(2, call("count", "{}").getAsJsonObject().get("count").getAsInt());
    }

    @AfterEach
    void rollBackFixtures() throws SQLException {
        if (connection != null) {
            try {
                connection.rollback();
            } finally {
                connection.close();
            }
        }
    }

    @Test
    void softDeleteRestrictsActiveChildrenAndPreservesRowsAndDeletionTimestamp() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE delete_parent (id integer, part integer, code integer, gone boolean NOT NULL, gone_at timestamp, PRIMARY KEY(id,part), UNIQUE(code,part))");
            statement.execute("CREATE TABLE delete_child (id integer PRIMARY KEY, code integer, part integer, gone boolean NOT NULL, gone_at timestamp, FOREIGN KEY(code,part) REFERENCES delete_parent(code,part))");
            statement.execute("CREATE TABLE plain_child (id integer, part integer, FOREIGN KEY(id,part) REFERENCES delete_parent(id,part))");
            statement.execute("INSERT INTO delete_parent VALUES (1,1,10,false,NULL),(1,2,10,false,NULL)");
            statement.execute("INSERT INTO delete_child VALUES (1,10,1,false,NULL),(2,10,2,false,NULL)");
        }
        var policy = new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at");
        FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("delete_parent"), output,
                Map.of("delete_parent", new FoundryTableConfiguration.TableOptions(List.of("delete", "select_one"), policy),
                        schema + ".delete_child", new FoundryTableConfiguration.TableOptions(List.of(), policy)));
        assertDatabaseError("delete_parent", "delete", "{\"id\":1,\"part\":1}", "23503", "active child");
        try (var statement = connection.createStatement()) {
            statement.execute("UPDATE delete_child SET gone=true,gone_at=now() WHERE id=1");
            statement.execute("INSERT INTO plain_child VALUES (1,1)");
        }
        assertDatabaseError("delete_parent", "delete", "{\"id\":1,\"part\":1}", "23503", "plain_child");
        try (var statement = connection.createStatement()) { statement.execute("DELETE FROM plain_child"); }
        assertEquals(1, callForTable("delete_parent", "delete", "{\"id\":1,\"part\":1}")
                .getAsJsonObject().get("affectedCount").getAsInt());
        assertTrue(callForTable("delete_parent", "select_one", "{\"id\":1,\"part\":1}").isJsonNull());
        assertFalse(callForTable("delete_parent", "select_one", "{\"id\":1,\"part\":2}").isJsonNull());
        java.sql.Timestamp deletedAt;
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT gone,gone_at FROM delete_parent WHERE id=1 AND part=1")) {
            assertTrue(rows.next()); assertTrue(rows.getBoolean(1)); deletedAt = rows.getTimestamp(2); assertNotNull(deletedAt);
        }
        // CURRENT_TIMESTAMP is constant within this fixture transaction; use an older stored value
        // so a mistaken rewrite on the second delete cannot pass merely because both calls share it.
        deletedAt = java.sql.Timestamp.valueOf("2000-01-01 00:00:00");
        try (var statement = connection.prepareStatement("UPDATE delete_parent SET gone_at=? WHERE id=1 AND part=1")) {
            statement.setTimestamp(1, deletedAt); statement.executeUpdate();
        }
        assertEquals(0, callForTable("delete_parent", "delete", "{\"id\":1,\"part\":1}")
                .getAsJsonObject().get("affectedCount").getAsInt());
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT gone_at FROM delete_parent WHERE id=1 AND part=1")) {
            assertTrue(rows.next()); assertEquals(deletedAt, rows.getTimestamp(1));
        }
        assertDatabaseError("delete_parent", "delete", "{\"id\":1}", "22023", "primary-key");
    }

    @Test
    void childInsertRejectsSoftDeletedParent() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE guarded_parent (id integer PRIMARY KEY, gone boolean NOT NULL, gone_at timestamp)");
            statement.execute("CREATE TABLE guarded_child (id integer PRIMARY KEY, parent_id integer DEFAULT 1 REFERENCES guarded_parent(id))");
            statement.execute("INSERT INTO guarded_parent VALUES (1,true,now()),(2,false,NULL)");
        }
        var policy = new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at");
        FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("guarded_child"), output,
                Map.of("guarded_child", new FoundryTableConfiguration.TableOptions(List.of("insert", "update", "update_list", "upsert"), null),
                        "guarded_parent", new FoundryTableConfiguration.TableOptions(List.of("delete"), policy)));
        assertDatabaseError("guarded_child", "insert", "{\"id\":1,\"parent_id\":1}", "23503", "parent");
        assertDatabaseError("guarded_child", "insert", "{\"id\":1}", "23503", "parent");
        assertDatabaseError("guarded_child", "insert", "[{\"id\":1,\"parent_id\":2},{\"id\":2,\"parent_id\":1}]", "23503", "parent");
        callForTable("guarded_child", "insert", "[{\"id\":1,\"parent_id\":2},{\"id\":2,\"parent_id\":null}]");
        assertDatabaseError("guarded_child", "update", "{\"id\":1,\"parent_id\":1}", "23503", "parent");
        assertDatabaseError("guarded_child", "update", "[{\"id\":1,\"parent_id\":null},{\"id\":2,\"parent_id\":1}]", "23503", "parent");
        callForTable("guarded_child", "update", "{\"id\":1}");
        callForTable("guarded_child", "update", "{\"id\":2,\"parent_id\":2}");
        assertDatabaseError("guarded_child", "update_list", "{\"ids\":[1,2],\"changes\":{\"parent_id\":1}}", "23503", "parent");
        var updated = callForTable("guarded_child", "update_list", "{\"ids\":[1,2,99],\"changes\":{\"parent_id\":2}}").getAsJsonObject();
        assertEquals(2, updated.get("affectedCount").getAsInt());
        assertEquals(JsonParser.parseString("[{\"id\":99}]"), updated.get("unmatchedKeys"));
        assertDatabaseError("guarded_child", "upsert", "{\"id\":1,\"parent_id\":1}", "23503", "parent");
        assertDatabaseError("guarded_child", "upsert", "{\"id\":3}", "23503", "parent");
        assertDatabaseError("guarded_child", "upsert", "[{\"id\":1,\"parent_id\":null},{\"id\":3,\"parent_id\":1}]", "23503", "parent");
        callForTable("guarded_child", "upsert", "{\"id\":1}");
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT parent_id FROM guarded_child ORDER BY id")) {
            assertTrue(rows.next()); assertEquals(2, rows.getInt(1));
            assertTrue(rows.next()); assertEquals(2, rows.getInt(1));
        }
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT count(*) FROM guarded_child")) {
            assertTrue(rows.next());
            assertEquals(2, rows.getInt(1));
        }
    }

    @Test
    void childReferenceMetadataPreservesCompositePairingAndUniqueTargets() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE reference_parent (id integer PRIMARY KEY, z integer, a integer, UNIQUE(z,a))");
            statement.execute("CREATE TABLE reference_child (first integer, second integer, direct integer, "
                    + "CONSTRAINT composite_reference FOREIGN KEY(second,first) REFERENCES reference_parent(z,a), "
                    + "CONSTRAINT direct_reference FOREIGN KEY(direct) REFERENCES reference_parent(id))");
        }
        var references = com.everyarrow.utilities.db.MetadataUtils.getChildReferences(connection, schema, "reference_parent");
        assertEquals(2, references.size());
        var composite = references.get(0);
        assertEquals("composite_reference", composite.name());
        assertEquals(schema, composite.childSchema());
        assertEquals("reference_child", composite.childTable());
        assertEquals(List.of(new com.everyarrow.utilities.db.MetadataUtils.ForeignKeyColumn("z", "second"),
                new com.everyarrow.utilities.db.MetadataUtils.ForeignKeyColumn("a", "first")), composite.columns());
        assertEquals("direct_reference", references.get(1).name());
        assertThrows(UnsupportedOperationException.class, () -> composite.columns().clear());
        assertEquals(references, com.everyarrow.utilities.db.MetadataUtils.getChildReferences(connection, schema, "reference_parent"));
        assertEquals(references, com.everyarrow.utilities.db.MetadataUtils.getParentReferences(connection, schema, "reference_child"));
        assertTrue(com.everyarrow.utilities.db.MetadataUtils.getParentReferences(connection, schema, "reference_parent").isEmpty());
    }

    @Test
    void updateListMatchesCompleteActiveKeysAndReportsUnmatchedKeys() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE lifecycle_list (id integer, part integer, label text NOT NULL, gone boolean NOT NULL, gone_at timestamp, PRIMARY KEY(id,part))");
            statement.execute("INSERT INTO lifecycle_list VALUES (1,1,'active',false,NULL),(1,2,'sibling',false,NULL),(1,3,'deleted',true,now())");
        }
        var options = new FoundryTableConfiguration.TableOptions(List.of("update_list", "select_one"),
                new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at"));
        var schemas = FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("lifecycle_list"), output,
                Map.of("lifecycle_list", options));
        var properties = schemas.get(schema + ".lifecycle_list_update_list").getAsJsonObject("properties");
        assertEquals("object", properties.getAsJsonObject("ids").getAsJsonObject("items").get("type").getAsString());
        assertFalse(properties.getAsJsonObject("changes").getAsJsonObject("properties").has("gone"));
        var result = callForTable("lifecycle_list", "update_list",
                "{\"ids\":[{\"id\":1,\"part\":1},{\"id\":1,\"part\":3},{\"id\":9,\"part\":1}],\"changes\":{\"label\":\"changed\"}}").getAsJsonObject();
        assertEquals(3, result.get("requestedCount").getAsInt());
        assertEquals(1, result.get("affectedCount").getAsInt());
        assertEquals(JsonParser.parseString("[{\"id\":1,\"part\":3},{\"id\":9,\"part\":1}]"), result.get("unmatchedKeys"));
        assertEquals("sibling", callForTable("lifecycle_list", "select_one", "{\"id\":1,\"part\":2}").getAsJsonObject().get("label").getAsString());
        assertDatabaseError("lifecycle_list", "update_list", "{\"ids\":[{\"id\":1,\"part\":1}],\"changes\":{\"label\":null}}", "23502", "label");
        assertEquals("changed", callForTable("lifecycle_list", "select_one", "{\"id\":1,\"part\":1}").getAsJsonObject().get("label").getAsString());
        assertDatabaseError("lifecycle_list", "update_list", "{\"ids\":[{\"id\":1,\"part\":1},{\"id\":\"1\",\"part\":1}],\"changes\":{\"label\":\"x\"}}", "22023", "Duplicate");
        assertDatabaseError("lifecycle_list", "update_list", "{\"ids\":[{\"id\":1}],\"changes\":{\"label\":\"x\"}}", "22023", "primary-key");
        assertDatabaseError("lifecycle_list", "update_list", "{\"ids\":[{\"id\":1,\"part\":1}],\"changes\":{\"gone\":true}}", "22023", "unsupported");
        var single = call("update_list", "{\"ids\":[1,99],\"changes\":{\"label\":\"single\"}}").getAsJsonObject();
        assertEquals(1, single.get("affectedCount").getAsInt());
        assertEquals(JsonParser.parseString("[{\"id\":99}]"), single.get("unmatchedKeys"));
    }

    @Test
    void configuredUpsertRejectsDeletedMatchesAndRollsBackOtherRows() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE lifecycle_upsert (id integer, part integer, label text DEFAULT 'default', gone boolean NOT NULL DEFAULT true, gone_at timestamp DEFAULT now(), PRIMARY KEY(id,part))");
            statement.execute("INSERT INTO lifecycle_upsert VALUES (1,1,'active',false,NULL),(1,2,'deleted',true,now())");
        }
        var options = new FoundryTableConfiguration.TableOptions(List.of("upsert", "select_one", "count"),
                new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at"));
        var schemas = FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("lifecycle_upsert"), output,
                Map.of("lifecycle_upsert", options));
        assertFalse(schemas.get(schema + ".lifecycle_upsert_upsert").getAsJsonArray("oneOf").get(0)
                .getAsJsonObject().getAsJsonObject("properties").has("gone"));
        callForTable("lifecycle_upsert", "upsert", "[{\"id\":1,\"part\":1},{\"id\":2,\"part\":1}]");
        var inserted = callForTable("lifecycle_upsert", "select_one", "{\"id\":2,\"part\":1}").getAsJsonObject();
        assertFalse(inserted.get("gone").getAsBoolean());
        assertTrue(inserted.get("gone_at").isJsonNull());
        assertEquals("default", inserted.get("label").getAsString());
        assertDatabaseError("lifecycle_upsert", "upsert", "[{\"id\":1,\"part\":1,\"label\":\"rollback\"},{\"id\":3,\"part\":1},{\"id\":1,\"part\":2}]",
                "22023", "soft-deleted");
        assertEquals("active", callForTable("lifecycle_upsert", "select_one", "{\"id\":1,\"part\":1}")
                .getAsJsonObject().get("label").getAsString());
        assertEquals(2, callForTable("lifecycle_upsert", "count", "{}").getAsJsonObject().get("count").getAsInt());
        assertDatabaseError("lifecycle_upsert", "upsert", "{\"id\":1,\"part\":2,\"gone\":false}", "22023", "unsupported upsert field");
    }

    @Test
    void upsertSeparatesInsertDefaultsFromPatchOmission() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE upsert_values (id integer, part integer, required_value text NOT NULL, label text DEFAULT 'default', PRIMARY KEY(id,part))");
            statement.execute("INSERT INTO upsert_values VALUES (1,1,'keep','original')");
        }
        FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("upsert_values"), output,
                Map.of("upsert_values", List.of("upsert", "select_one", "count")));
        callForTable("upsert_values", "upsert", "[{\"id\":1,\"part\":1},{\"id\":1,\"part\":2,\"required_value\":\"new\",\"label\":\"supplied\"},{\"id\":2,\"part\":1,\"required_value\":\"new\"}]");
        var original = callForTable("upsert_values", "select_one", "{\"id\":1,\"part\":1}").getAsJsonObject();
        assertEquals("keep", original.get("required_value").getAsString());
        assertEquals("original", original.get("label").getAsString());
        assertEquals("supplied", callForTable("upsert_values", "select_one", "{\"id\":1,\"part\":2}").getAsJsonObject().get("label").getAsString());
        assertEquals("default", callForTable("upsert_values", "select_one", "{\"id\":2,\"part\":1}").getAsJsonObject().get("label").getAsString());
        callForTable("upsert_values", "upsert", "{\"id\":1,\"part\":1,\"label\":null}");
        assertTrue(callForTable("upsert_values", "select_one", "{\"id\":1,\"part\":1}").getAsJsonObject().get("label").isJsonNull());
        assertDatabaseError("upsert_values", "upsert", "[{\"id\":1,\"part\":1,\"label\":\"rollback\"},{\"id\":3,\"part\":1}]", "23502", "required_value");
        assertTrue(callForTable("upsert_values", "select_one", "{\"id\":1,\"part\":1}").getAsJsonObject().get("label").isJsonNull());
        assertEquals(3, callForTable("upsert_values", "count", "{}").getAsJsonObject().get("count").getAsInt());
    }

    @Test
    void configuredInsertCreatesOnlyActiveRecordsAndRejectsLifecycleInputs() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE lifecycle_insert (id integer PRIMARY KEY, label text DEFAULT 'default', gone boolean NOT NULL DEFAULT true, gone_at timestamp DEFAULT now())");
        }
        var options = new FoundryTableConfiguration.TableOptions(List.of("insert", "select_one", "count"),
                new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at"));
        var schemas = FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("lifecycle_insert"), output,
                Map.of("lifecycle_insert", options));
        var rowSchema = schemas.get(schema + ".lifecycle_insert_insert").getAsJsonArray("oneOf").get(0).getAsJsonObject();
        assertFalse(rowSchema.getAsJsonObject("properties").has("gone"));
        assertFalse(rowSchema.getAsJsonObject("properties").has("gone_at"));
        callForTable("lifecycle_insert", "insert", "[{\"id\":1},{\"id\":2,\"label\":null}]");
        var first = callForTable("lifecycle_insert", "select_one", "{\"id\":1}").getAsJsonObject();
        assertFalse(first.get("gone").getAsBoolean());
        assertTrue(first.get("gone_at").isJsonNull());
        assertEquals("default", first.get("label").getAsString());
        assertTrue(callForTable("lifecycle_insert", "select_one", "{\"id\":2}").getAsJsonObject().get("label").isJsonNull());
        for (String field : List.of("\"gone\":false", "\"gone_at\":null")) {
            assertDatabaseError("lifecycle_insert", "insert", "[{\"id\":3},{\"id\":4," + field + "}]", "22023", "lifecycle");
            assertEquals(2, callForTable("lifecycle_insert", "count", "{}").getAsJsonObject().get("count").getAsInt());
        }
    }

    @Test
    void configuredPatchRejectsDeletedTargetsAndLifecycleChangesAtomically() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE lifecycle_patch (id integer, part integer, label text, gone boolean NOT NULL, gone_at timestamp, PRIMARY KEY(id,part))");
            statement.execute("INSERT INTO lifecycle_patch VALUES (1,1,'active',false,NULL),(1,2,'deleted',true,now())");
        }
        var options = new FoundryTableConfiguration.TableOptions(List.of("update", "select_one"),
                new FoundryTableConfiguration.SoftDeleteColumns("gone", "gone_at"));
        var schemas = FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("lifecycle_patch"), output,
                Map.of("lifecycle_patch", options));
        var properties = schemas.get(schema + ".lifecycle_patch_update").getAsJsonArray("oneOf")
                .get(0).getAsJsonObject().getAsJsonObject("properties");
        assertFalse(properties.has("gone"));
        assertFalse(properties.has("gone_at"));
        assertTrue(properties.has("label"));
        callForTable("lifecycle_patch", "update", "{\"id\":1,\"part\":1,\"label\":\"changed\"}");
        callForTable("lifecycle_patch", "update", "{\"id\":1,\"part\":1}");
        assertEquals("changed", callForTable("lifecycle_patch", "select_one", "{\"id\":1,\"part\":1}")
                .getAsJsonObject().get("label").getAsString());
        assertDatabaseError("lifecycle_patch", "update",
                "[{\"id\":1,\"part\":1,\"label\":\"rollback\"},{\"id\":1,\"part\":2,\"label\":\"restore\"}]",
                "22023", "soft-deleted");
        assertEquals("changed", callForTable("lifecycle_patch", "select_one", "{\"id\":1,\"part\":1}")
                .getAsJsonObject().get("label").getAsString());
        for (String field : List.of("\"gone\":true", "\"gone_at\":null")) {
            assertDatabaseError("lifecycle_patch", "update", "{\"id\":1,\"part\":1," + field + "}",
                    "22023", "unsupported update field");
        }
        callForTable("lifecycle_patch", "update", "{\"id\":1,\"part\":1,\"label\":null}");
        assertTrue(callForTable("lifecycle_patch", "select_one", "{\"id\":1,\"part\":1}")
                .getAsJsonObject().get("label").isJsonNull());
    }

    @Test
    void configuredPolicyExcludesDeletedRowsFromPagesCountsAndExistence() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE lifecycle_items (id integer PRIMARY KEY, gone boolean NOT NULL, gone_at timestamp, parent_id integer REFERENCES parents(id))");
            statement.execute("INSERT INTO lifecycle_items VALUES (1,false,NULL,1),(2,true,now(),1),(3,false,NULL,1),(4,true,now(),1)");
            statement.execute("CREATE TABLE lifecycle_keys (id integer, variant integer, gone boolean NOT NULL, gone_at timestamp, PRIMARY KEY(id,variant))");
            statement.execute("INSERT INTO lifecycle_keys VALUES (1,1,false,NULL),(1,2,true,now())");
        }
        var configured = FoundryTableConfiguration.parse(JsonParser.parseString("""
                {"lifecycle_items":{"functions":["select_one","select_all","select_by_fk","count_by_fk","count","exists"],
                 "soft_delete":{"deleted_column":"gone","deleted_at_column":"gone_at"}}}
                """).getAsJsonObject());
        FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("lifecycle_items"), output, configured);
        FoundrySqlFunctionGenerator.generateConfiguredTables(connection, schema, List.of("lifecycle_keys"), output,
                Map.of("lifecycle_keys", configured.get("lifecycle_items")));
        assertEquals(1, callForTable("lifecycle_items", "select_one", "{\"id\":1}").getAsJsonObject().get("id").getAsInt());
        assertTrue(callForTable("lifecycle_items", "select_one", "{\"id\":2,\"gone\":false}").isJsonNull());
        assertEquals(1, callForTable("lifecycle_keys", "select_one", "{\"id\":1,\"variant\":1}").getAsJsonObject().get("variant").getAsInt());
        assertTrue(callForTable("lifecycle_keys", "select_one", "{\"id\":1,\"variant\":2}").isJsonNull());
        var fkRows = callForTable("lifecycle_items", "select_by_parent_id", "{\"filter.parent_id\":1}").getAsJsonObject().getAsJsonArray("data");
        assertEquals(2, fkRows.size());
        for (JsonElement row : fkRows) assertFalse(row.getAsJsonObject().get("gone").getAsBoolean());
        assertEquals(2, callForTable("lifecycle_items", "count_by_parent_id", "{\"parent_id\":1}").getAsJsonObject().get("count").getAsInt());
        var page = callForTable("lifecycle_items", "select_all_with_filters", "{\"page\":2,\"page_size\":1}").getAsJsonObject();
        assertEquals(3, page.getAsJsonArray("data").get(0).getAsJsonObject().get("id").getAsInt());
        assertEquals(2, page.getAsJsonObject("pagination").get("total_items").getAsInt());
        assertEquals(2, callForTable("lifecycle_items", "count", "{}").getAsJsonObject().get("count").getAsInt());
        assertFalse(callForTable("lifecycle_items", "exists", "{\"filter.id\":2}").getAsJsonObject().get("exists").getAsBoolean());
        assertTrue(callForTable("lifecycle_items", "exists", "{\"filter.id\":1}").getAsJsonObject().get("exists").getAsBoolean());
        var deletedFilter = callForTable("lifecycle_items", "select_all_with_filters", "{\"filter.gone\":true}").getAsJsonObject();
        assertEquals(0, deletedFilter.getAsJsonArray("data").size());
        assertEquals(0, deletedFilter.getAsJsonObject("pagination").get("total_items").getAsInt());
        assertEquals(0, callForTable("lifecycle_items", "count", "{\"filter.gone\":true}").getAsJsonObject().get("count").getAsInt());
        assertFalse(callForTable("lifecycle_items", "exists", "{\"filter.gone\":true}").getAsJsonObject().get("exists").getAsBoolean());
    }

    @ParameterizedTest
    @ValueSource(strings = {"select_all_with_filters", "count", "exists"})
    void numericSqlExpressionsAreRejectedAsValues(String action) throws SQLException {
        assertDatabaseError(action, "{\"filter.id\":\"1 OR 1=1\"}", "22P02", "integer");
        assertDatabaseError(action, "{\"filter.id\":\"1; DELETE FROM items\"}", "22P02", "integer");
        assertEquals(2, call("count", "{}").getAsJsonObject().get("count").getAsInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"select_all_with_filters", "count", "exists"})
    void malformedBooleanRetainsItsDatabaseError(String action) throws SQLException {
        assertDatabaseError(action, "{\"filter.enabled\":\"not-a-boolean\"}", "22P02", "boolean");
    }

    @Test
    void allReadMethodsReachRegistryAndPostmanFromDatabaseDiscovery() throws Exception {
        var endpoints = FoundryDbScanner.scanDatabase(connection, connection.getCatalog(), List.of(schema),
                        false, generatedSchemas).stream()
                .filter(service -> generatedSchemas.containsKey(schema + "." + service.function()))
                .toList();
        // Unconfigured Soft Delete is rejected; the fixture explicitly generates Hard Delete.
        assertEquals(12, endpoints.size());
        assertFalse(endpoints.stream().anyMatch(service -> service.function().equals("items_delete")));
        Path registryPath = output.resolve("registry-methods.json");
        Path postmanPath = output.resolve("postman-methods.json");
        FoundryJsonServiceRegistryWriter.write(registryPath, endpoints, generatedSchemas);
        FoundryPostmanCollectionGenerator.writeCollection(endpoints, postmanPath, generatedSchemas);
        int reads = 0;
        for (JsonElement entry : JsonParser.parseString(Files.readString(registryPath)).getAsJsonArray()) {
            JsonObject service = entry.getAsJsonObject();
            String operation = service.getAsJsonObject("requestSchema").get("x-foundry-operation").getAsString();
            if (List.of("select_one", "select_all", "select_many", "select_by_fk", "count", "count_by_fk", "exists")
                    .contains(operation)) {
                assertEquals("GET", service.get("httpMethod").getAsString());
                reads++;
            }
        }
        assertEquals(7, reads);
        int getRequests = 0;
        for (JsonElement item : JsonParser.parseString(Files.readString(postmanPath)).getAsJsonObject().getAsJsonArray("item")) {
            JsonObject request = item.getAsJsonObject().getAsJsonObject("request");
            if ("GET".equals(request.get("method").getAsString())) {
                assertFalse(request.has("body"));
                assertTrue(request.getAsJsonObject("url").has("query"));
                getRequests++;
            }
        }
        assertEquals(7, getRequests);
    }

    @Test
    void validFiltersAndSkippedNullsRemainUsable() throws SQLException {
        assertEquals(1, call("select_all_with_filters", "{\"filter.id\":\"1\"}").getAsJsonObject().getAsJsonArray("data").size());
        assertEquals(1, call("count", "{\"filter.enabled\":\"true\"}").getAsJsonObject().get("count").getAsInt());
        assertTrue(call("exists", "{\"filter.id\":\"2\"}").getAsJsonObject().get("exists").getAsBoolean());
        assertEquals(2, call("count", "{\"filter.id\":null}").getAsJsonObject().get("count").getAsInt());
        assertEquals(2, call("select_all_with_filters", "{\"filter.id\":null}").getAsJsonObject().getAsJsonArray("data").size());
        assertEquals(false, call("exists", "{\"filter.id\":null}").getAsJsonObject().get("exists").getAsBoolean());
        for (String filters : List.of("{}", "{\"filter.id\":null,\"filter.enabled\":true}",
                "{\"filter.id\":1,\"filter.enabled\":true}", "{\"filter.id\":999}")) {
            int rows = call("select_all_with_filters", filters).getAsJsonObject().getAsJsonArray("data").size();
            assertEquals(rows, call("count", filters).getAsJsonObject().get("count").getAsInt());
        }
    }

    @Test
    void generatedDiscoveryExcludesStaleAndPrefixOverlappingFunctions() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE FUNCTION " + schema
                    + ".items_old_delete(params JSON) RETURNS JSON LANGUAGE SQL AS $$ SELECT params $$");
            statement.execute("CREATE FUNCTION " + schema
                    + ".items_extra_select_one(params JSON) RETURNS JSON LANGUAGE SQL AS $$ SELECT params $$");
        }
        var services = FoundryDbScanner.scanGeneratedFunctions(connection, "test", List.of(schema), false, generatedSchemas);
        assertEquals(generatedSchemas.keySet(), services.stream()
                .map(service -> FoundryRequestSchemaGenerator.key(service.schema(), service.function()))
                .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void numberedPagesReportTotalsEvenBeyondTheLastPage() throws SQLException {
        JsonObject second = call("select_all_with_filters", "{\"page\":2,\"page_size\":1}").getAsJsonObject();
        assertEquals(2, second.getAsJsonArray("data").get(0).getAsJsonObject().get("id").getAsInt());
        JsonObject pagination = second.getAsJsonObject("pagination");
        assertEquals(2, pagination.get("total_items").getAsInt());
        assertEquals(2, pagination.get("total_pages").getAsInt());
        assertTrue(pagination.get("has_previous").getAsBoolean());
        assertFalse(pagination.get("has_next").getAsBoolean());
        JsonObject beyond = call("select_all_with_filters", "{\"page\":100,\"page_size\":1}").getAsJsonObject();
        assertEquals(0, beyond.getAsJsonArray("data").size());
        assertEquals(2, beyond.getAsJsonObject("pagination").get("total_items").getAsInt());
        JsonObject empty = call("select_all_with_filters", "{\"filter.id\":999}").getAsJsonObject();
        assertEquals(0, empty.getAsJsonArray("data").size());
        assertEquals(0, empty.getAsJsonObject("pagination").get("total_pages").getAsInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"page\":0}", "{\"page\":null}", "{\"page\":1.5}",
            "{\"page_size\":0}", "{\"page_size\":201}", "{\"id\":1}"})
    void malformedOrAmbiguousPageParametersAreRejected(String input) throws SQLException {
        assertDatabaseError("select_all_with_filters", input, "22023", "page");
    }

    @Test
    void pageNamedColumnsAreDistinctFromPagingControls() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE paging_names (page integer PRIMARY KEY, page_size integer, requested_page integer, requested_size integer)");
            statement.execute("INSERT INTO paging_names VALUES (1, 20, 100, 200), (2, 40, 300, 400)");
        }
        var schemas = FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("paging_names"),
                output, Map.of("paging_names", List.of("select_all")));
        JsonObject properties = schemas.get(schema + ".paging_names_select_all_with_filters").getAsJsonObject("properties");
        assertTrue(properties.has("page"));
        assertTrue(properties.has("filter.page"));
        assertTrue(properties.has("page_size"));
        assertTrue(properties.has("filter.page_size"));
        JsonObject result = callForTable("paging_names", "select_all_with_filters",
                "{\"page\":1,\"page_size\":1,\"filter.page\":2}").getAsJsonObject();
        assertEquals(2, result.getAsJsonArray("data").get(0).getAsJsonObject().get("page").getAsInt());
        assertEquals(1, result.getAsJsonObject("pagination").get("total_items").getAsInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"select_all_with_filters", "count", "exists"})
    void filteredReadsRejectNonObjectInputs(String action) throws SQLException {
        assertDatabaseError(action, "[]", "22023", "JSON object");
    }

    @Test
    void sharedSelectTemplatesPreserveInvalidKeyErrors() throws SQLException {
        assertDatabaseError("select_one", "{\"id\":\"bad\"}", "22P02", "integer");
        assertDatabaseError("select_by_parent_id", "{\"filter.parent_id\":\"bad\"}", "22P02", "integer");
    }

    @Test
    void sharedScalarForeignKeyProviderExecutesWithoutNestedAggregates() throws Exception {
        String sql = new com.everyarrow.utilities.templates.providers.postgres.procedures.select.SelectProvider(
                "multi", connection, schema, "items", List.of()).getResolvedTemplateText();
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
        try (var statement = connection.prepareStatement("SELECT " + schema + ".items_select_by_parent_id(?::integer)")) {
            statement.setInt(1, 1);
            try (var result = statement.executeQuery()) {
                assertTrue(result.next());
                var rows = com.google.gson.JsonParser.parseString(result.getString(1)).getAsJsonArray();
                assertEquals(call("count_by_parent_id", "{\"parent_id\":1}")
                        .getAsJsonObject().get("count").getAsInt(), rows.size());
            }
        }
    }

    @Test
    void primaryKeyMetadataUsesDeclaredOrderInsteadOfAlphabeticalColumnOrder() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE " + schema
                    + ".key_order (a integer, z integer, PRIMARY KEY (z, a))");
        }
        assertEquals(List.of("z", "a"),
                com.everyarrow.utilities.db.MetadataUtils.getTableMetadata(connection, schema, "key_order").getPrimaryKeys());
    }

    @Test
    void everyOtherActionPreservesItsInvalidKeyError() throws SQLException {
        for (String action : List.of("update", "upsert", "hard_delete")) {
            assertDatabaseError(action,
                    "{\"id\":\"bad\",\"parent_id\":1,\"enabled\":true,\"label\":\"test\"}", "22P02", "integer");
        }
        assertDatabaseError("select_many", "{\"ids\":[\"bad\"]}", "22P02", "integer");
        assertDatabaseError("update_list", "{\"ids\":[\"bad\"],\"changes\":{\"label\":\"test\"}}", "22P02", "integer");
        assertDatabaseError("count_by_parent_id", "{\"parent_id\":\"bad\"}", "22P02", "integer");
    }

    @Test
    void insertConstraintFailurePreservesCauseAndRollsBackWholeStatement() throws SQLException {
        assertDatabaseError("insert", """
                [{"id":3,"parent_id":1,"enabled":true,"label":"valid"},
                 {"id":-1,"parent_id":1,"enabled":true,"label":"invalid"}]
                """, "23514", "positive_item_id");
        assertEquals(2, call("count", "{}").getAsJsonObject().get("count").getAsInt());
    }

    @Test
    void insertUsesDefaultsOnlyForOmittedFieldsAndRollsBackInvalidBatch() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE default_items (
                        id integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                        title text NOT NULL DEFAULT 'untitled',
                        note text DEFAULT 'default-note',
                        enabled boolean NOT NULL DEFAULT true
                    )
                    """);
        }
        FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("default_items"), output,
                Map.of("default_items", List.of("insert")));
        callForTable("default_items", "insert", """
                [{"title":"O'Brien","enabled":false},{"note":null},{}]
                """);
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT title, note, enabled FROM " + schema + ".default_items ORDER BY id")) {
            assertTrue(result.next());
            assertEquals("O'Brien", result.getString("title"));
            assertEquals("default-note", result.getString("note"));
            assertFalse(result.getBoolean("enabled"));
            assertTrue(result.next());
            assertEquals("untitled", result.getString("title"));
            assertNull(result.getString("note"));
            assertTrue(result.getBoolean("enabled"));
            assertTrue(result.next());
            assertEquals("untitled", result.getString("title"));
            assertEquals("default-note", result.getString("note"));
            assertFalse(result.next());
        }
        assertDatabaseError("default_items", "insert", """
                [{"title":"would-insert"},{"title":null}]
                """, "23502", "title");
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + schema + ".default_items")) {
            assertTrue(result.next());
            assertEquals(3, result.getInt(1));
        }
    }

    @Test
    void insertRejectsEmptyAndUnknownInputWithoutPartialWrites() throws SQLException {
        assertDatabaseError("insert", "[]", "22023", "At least one");
        assertDatabaseError("insert", "[null]", "22023", "At least one");
        assertDatabaseError("insert", "[{\"id\":3,\"parent_id\":1,\"enabled\":true,\"label\":\"valid\"},{\"typo\":1}]",
                "22023", "unsupported insert field");
        assertEquals(2, call("count", "{}").getAsJsonObject().get("count").getAsInt());
    }

    @Test
    void identityOnlyInsertUsesDatabaseDefaultsForEachRecord() throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE identity_only(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
        }
        FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("identity_only"), output,
                Map.of("identity_only", List.of("insert")));
        var unsupported = assertThrows(IllegalArgumentException.class, () ->
                FoundrySqlFunctionGenerator.generateForTables(connection, schema, List.of("identity_only"), output,
                        Map.of("identity_only", List.of("upsert"))));
        assertTrue(unsupported.getMessage().contains("Upsert requires"));
        callForTable("identity_only", "insert", "{}");
        callForTable("identity_only", "insert", "[{},{}]");
        assertDatabaseError("identity_only", "insert", "{\"id\":99}", "22023", "unsupported insert field");
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT count(*),count(DISTINCT id) FROM identity_only")) {
            assertTrue(rows.next());
            assertEquals(3, rows.getInt(1));
            assertEquals(3, rows.getInt(2));
        }
    }

    @Test
    void realColumnNullabilitySurvivesMetadataEnrichmentAndReachesSchemas() throws SQLException {
        MetadataUtils.TableMetadata metadata = MetadataUtils.getTableMetadata(connection, schema, "keyed_items");
        assertEquals(Boolean.TRUE, metadata.getColumnsByName().get("label").getNullable());
        assertEquals(Boolean.FALSE, metadata.getColumnsByName().get("required_value").getNullable());
        assertTrue(metadata.getRequiredInsertColumns().contains("required_value"));
        assertFalse(metadata.getRequiredInsertColumns().contains("label"));
        assertFalse(metadata.getRequiredInsertColumns().contains("derived"));
        JsonObject insert = FoundryRequestSchemaGenerator.generate(schema, "keyed_items", metadata,
                        List.of("insert"), List.of()).get(schema + ".keyed_items_insert")
                .getAsJsonArray("oneOf").get(0).getAsJsonObject();
        assertEquals("null", insert.getAsJsonObject("properties").getAsJsonObject("label")
                .getAsJsonArray("type").get(1).getAsString());
        assertTrue(insert.getAsJsonArray("required").contains(new JsonPrimitive("required_value")));
    }

    @Test
    void skippedFunctionsDoNotPublishRequestSchemas() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE key_only (id integer PRIMARY KEY)");
            statement.execute("CREATE TABLE owned_key (id integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY, label text)");
        }
        Map<String, JsonObject> schemas = FoundrySqlFunctionGenerator.generateForTables(
                connection, schema, List.of("key_only", "owned_key"), output,
                Map.of("key_only", List.of("update", "update_list", "select_one"),
                        "owned_key", List.of("select_one")));
        assertTrue(schemas.containsKey(schema + ".key_only_select_one"));
        assertTrue(schemas.containsKey(schema + ".owned_key_select_one"));
        assertFalse(schemas.containsKey(schema + ".key_only_update"));
        assertFalse(schemas.containsKey(schema + ".key_only_update_list"));
        assertFalse(schemas.containsKey(schema + ".owned_key_upsert"));
    }

    @Test
    void patchTargetsCompleteKeyPreservesOmissionAndAllowsExplicitNull() throws SQLException {
        callForTable("keyed_items", "update", "{\"id\":1,\"variant\":1,\"label\":\"changed\"}");
        JsonElement changed = callForTable("keyed_items", "select_one", "{\"id\":1,\"variant\":1}");
        assertEquals("changed", changed.getAsJsonObject().get("label").getAsString());
        assertEquals("CHANGED", changed.getAsJsonObject().get("derived").getAsString());
        assertEquals("keep", changed.getAsJsonObject().get("required_value").getAsString());
        assertEquals("sibling", callForTable("keyed_items", "select_one", "{\"id\":1,\"variant\":2}")
                .getAsJsonObject().get("label").getAsString());
        callForTable("keyed_items", "update", "{\"id\":1,\"variant\":1,\"label\":null}");
        assertTrue(callForTable("keyed_items", "select_one", "{\"id\":1,\"variant\":1}")
                .getAsJsonObject().get("label").isJsonNull());
    }

    @ParameterizedTest
    @ValueSource(strings = {"select_one", "update", "hard_delete"})
    void compositeRecordActionsRejectIncompleteKeys(String action) throws SQLException {
        assertDatabaseError("keyed_items", action, "{\"id\":1}", "22023", "primary-key");
        assertDatabaseError("keyed_items", action, "{\"id\":1,\"variant\":null}", "22023", "primary-key");
        assertEquals("sibling", callForTable("keyed_items", "select_one", "{\"id\":1,\"variant\":2}")
                .getAsJsonObject().get("label").getAsString());
    }

    @Test
    void compositeHardDeleteLeavesSiblingRecordAlone() throws SQLException {
        callForTable("keyed_items", "hard_delete", "{\"id\":1,\"variant\":1}");
        assertEquals("sibling", callForTable("keyed_items", "select_one", "{\"id\":1,\"variant\":2}")
                .getAsJsonObject().get("label").getAsString());
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + schema + ".keyed_items")) {
            assertTrue(result.next());
            assertEquals(1, result.getInt(1));
        }
    }

    @Test
    void patchRejectsGeneratedFieldsAndNonNullableNulls() throws SQLException {
        assertDatabaseError("keyed_items", "update", "{\"id\":1,\"variant\":1,\"derived\":\"bad\"}",
                "22023", "unsupported update field");
        assertDatabaseError("keyed_items", "update", "{\"id\":1,\"variant\":1,\"required_value\":null}",
                "23502", "required_value");
    }

    @Test
    void validationFailuresAreExceptionsInsteadOfSuccessfulJsonResults() throws SQLException {
        String row = "{\"id\":3,\"parent_id\":1,\"enabled\":true,\"label\":\"test\"}";
        String tooMany = "[" + String.join(",", java.util.Collections.nCopies(1001, row)) + "]";
        assertDatabaseError("insert", tooMany, "22023", "Maximum 1000");
        assertDatabaseError("upsert", tooMany, "22023", "Maximum 1000");
        String tooManyUpdates = "[" + String.join(",", java.util.Collections.nCopies(11, row)) + "]";
        assertDatabaseError("update", tooManyUpdates, "22023", "Maximum 10");
        assertDatabaseError("update_list", "{\"ids\":1,\"changes\":{\"label\":\"x\"}}", "22023", "ids must");
    }

    private void assertDatabaseError(String action, String json, String state, String message) throws SQLException {
        assertDatabaseError("items", action, json, state, message);
    }

    private void assertDatabaseError(String table, String action, String json, String state, String message) throws SQLException {
        Savepoint beforeCall = connection.setSavepoint();
        try {
            SQLException failure = assertThrows(SQLException.class, () -> callForTable(table, action, json));
            assertEquals(state, failure.getSQLState());
            assertTrue(failure.getMessage().contains(message), "Expected original PostgreSQL error context");
        } finally {
            connection.rollback(beforeCall);
            connection.releaseSavepoint(beforeCall);
        }
    }

    private JsonElement call(String action, String json) throws SQLException {
        return callForTable("items", action, json);
    }

    private JsonElement callForTable(String table, String action, String json) throws SQLException {
        // The function identifier consists solely of this fixture's schema and fixed test action names.
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT " + schema + "." + table + "_" + action + "(?::json)::text")) {
            statement.setString(1, json);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                String resultJson = result.getString(1);
                return resultJson == null ? JsonNull.INSTANCE : JsonParser.parseString(resultJson);
            }
        }
    }

    private static void copyEnvironmentProperty(Properties properties, String property, String variable) {
        String value = System.getenv(variable);
        if (value != null) {
            properties.setProperty(property, value);
        }
    }
}
