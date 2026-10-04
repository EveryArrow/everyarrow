package com.everyarrow.eventengine.tests.routing;

import com.everyarrow.eventengine.tests.EngineHarness;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.core.services.runtime.GenericProcessHandler;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.db.MetadataUtils;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.templates.providers.postgres.procedures.SoftDeletePolicy;
import com.everyarrow.utilities.templates.providers.postgres.procedures.select.SelectManyProvider;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.*;
import java.sql.DriverManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class GeneratedListHttpTest {
    @Test void executesGeneratedSoftDeleteListThroughGenericHandler() throws Exception {
        String jdbc = System.getenv("FOUNDRY_TEST_JDBC_URL");
        assumeTrue(jdbc != null && !jdbc.isBlank(), "Requires approved disposable database");
        URI address = URI.create(jdbc.substring(5));
        String schema = "foundry_http_" + UUID.randomUUID().toString().replace("-", "");
        Map<String, String> previous = new LinkedHashMap<>();
        try (var setup = DriverManager.getConnection(jdbc, System.getenv("FOUNDRY_TEST_DB_USER"), System.getenv("FOUNDRY_TEST_DB_PASSWORD"));
             var statement = setup.createStatement()) {
            statement.execute("CREATE SCHEMA " + schema);
            try (var harness = EngineHarness.start(); var client = HttpClient.newHttpClient()) {
                Map<String, String> config = Map.of("DB_HOST", address.getHost(), "DB_PORT", Integer.toString(address.getPort()),
                        "DB_NAME", address.getPath().substring(1), "DB_USERNAME", System.getenv("FOUNDRY_TEST_DB_USER"),
                        "DB_PASSWORD", System.getenv("FOUNDRY_TEST_DB_PASSWORD"), "DB_SSL_MODE", "disable", "EA_EVENT_MANAGER_MODE", "database");
                config.forEach((key, value) -> { previous.put(key, Environment.getInstance().get(key, "")); Environment.put(key, value); });
                statement.execute("SET search_path = " + schema + ", public");
                statement.execute("CREATE TABLE items (id integer, part integer, gone boolean NOT NULL, gone_at timestamp, PRIMARY KEY(id,part))");
                statement.execute("INSERT INTO items VALUES(1,1,false,NULL),(1,2,true,now())");
                statement.execute(SelectManyProvider.generate(MetadataUtils.getTableMetadata(setup, schema, "items"), "items", new SoftDeletePolicy("gone", "gone_at")));
                var def = new ServiceCallDefinition();
                def.setServiceType("tests.generated.list");
                def.setDbDatabase(address.getPath().substring(1));
                def.setDbSchema(schema);
                def.setDbFunction("items_select_many");
                def.annotations = new ServiceCallDefinition.Annotations();
                def.annotations.call = new ServiceCallDefinition.CallMeta();
                def.annotations.call.open = true;
                def.annotations.requestSchema = JsonParser.parseString("""
                        {"properties":{"ids":{"type":"array","items":{"type":"object"}}}}
                        """).getAsJsonObject();
                var route = new ServiceCallDefinition.RestRouteMeta();
                route.method = "GET"; route.path = "/tests/generated-list"; def.setRestRoute(route);
                harness.getEngine().getRegistry().register(def.getServiceType(), new GenericProcessHandler(harness.getEngine()), def);
                String keys = java.net.URLEncoder.encode("[{\"id\":1,\"part\":1},{\"id\":1,\"part\":2},{\"id\":9,\"part\":1}]", java.nio.charset.StandardCharsets.UTF_8);
                var response = client.send(HttpRequest.newBuilder(URI.create(harness.getBaseUrl() + route.path + "?ids=" + keys))
                        .timeout(java.time.Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode(), response.body());
                var result = JsonParser.parseString(response.body()).getAsJsonObject();
                assertEquals(1, result.get("matchedCount").getAsInt());
                assertEquals(JsonParser.parseString("[{\"id\":1,\"part\":2},{\"id\":9,\"part\":1}]"), result.get("unmatchedKeys"));
                statement.execute("INSERT INTO items VALUES(2,1,false,NULL),(3,1,false,NULL)");
                statement.execute(com.everyarrow.utilities.templates.providers.postgres.procedures.select.SelectProvider
                        .generateSelectPage(MetadataUtils.getTableMetadata(setup, schema, "items"), schema, "items", "gone"));
                var pageDef = new ServiceCallDefinition();
                pageDef.setServiceType("tests.generated.page");
                pageDef.setDbDatabase(address.getPath().substring(1));
                pageDef.setDbSchema(schema);
                pageDef.setDbFunction("items_select_all_with_filters");
                pageDef.annotations = new ServiceCallDefinition.Annotations();
                pageDef.annotations.call = new ServiceCallDefinition.CallMeta();
                pageDef.annotations.call.open = true;
                var pageRoute = new ServiceCallDefinition.RestRouteMeta();
                pageRoute.method = "GET"; pageRoute.path = "/tests/generated-page";
                pageDef.setRestRoute(pageRoute);
                harness.getEngine().getRegistry().register(pageDef.getServiceType(), new GenericProcessHandler(harness.getEngine()), pageDef);
                String pageUrl = harness.getBaseUrl() + pageRoute.path;
                var first = get(client, pageUrl + "?page=1&page_size=2");
                assertEquals(2, first.getAsJsonArray("data").size());
                assertEquals(3, first.getAsJsonObject("pagination").get("total_items").getAsInt());
                assertTrue(first.getAsJsonObject("pagination").get("has_next").getAsBoolean());
                var second = get(client, pageUrl + "?page=2&page_size=2");
                assertEquals(3, second.getAsJsonArray("data").get(0).getAsJsonObject().get("id").getAsInt());
                assertFalse(second.getAsJsonObject("pagination").get("has_next").getAsBoolean());
                var filtered = get(client, pageUrl + "?page=1&page_size=2&filter.id=1");
                assertEquals(1, filtered.getAsJsonObject("pagination").get("total_items").getAsInt());
                assertEquals(1, filtered.getAsJsonArray("data").size());
                statement.execute("CREATE TABLE parents(id integer PRIMARY KEY); INSERT INTO parents VALUES(1),(2)");
                statement.execute("ALTER TABLE items ADD FOREIGN KEY(part) REFERENCES parents(id)");
                statement.execute(com.everyarrow.utilities.templates.providers.postgres.procedures.select.SelectProvider
                        .generateSelectByForeignKey(MetadataUtils.getTableMetadata(setup, schema, "items"), "items", List.of("part"), "gone"));
                var fkDef = new ServiceCallDefinition();
                fkDef.setServiceType("tests.generated.fk-page");
                fkDef.setDbDatabase(address.getPath().substring(1));
                fkDef.setDbSchema(schema);
                fkDef.setDbFunction("items_select_by_part");
                fkDef.annotations = new ServiceCallDefinition.Annotations();
                fkDef.annotations.call = new ServiceCallDefinition.CallMeta();
                fkDef.annotations.call.open = true;
                var fkRoute = new ServiceCallDefinition.RestRouteMeta();
                fkRoute.method = "GET"; fkRoute.path = "/tests/generated-fk-page";
                fkDef.setRestRoute(fkRoute);
                harness.getEngine().getRegistry().register(fkDef.getServiceType(), new GenericProcessHandler(harness.getEngine()), fkDef);
                var fkPage = get(client, harness.getBaseUrl() + fkRoute.path + "?%66ilter.part=1&page=2&page_size=1");
                assertEquals(2, fkPage.getAsJsonArray("data").get(0).getAsJsonObject().get("id").getAsInt());
                assertEquals(3, fkPage.getAsJsonObject("pagination").get("total_items").getAsInt());
                var deletedFkPage = get(client, harness.getBaseUrl() + fkRoute.path + "?filter.part=2&page_size=1");
                assertTrue(deletedFkPage.getAsJsonArray("data").isEmpty());
                assertEquals(0, deletedFkPage.getAsJsonObject("pagination").get("total_items").getAsInt());
                var invalidPage = client.send(HttpRequest.newBuilder(URI.create(
                                harness.getBaseUrl() + fkRoute.path + "?filter.part=1&page=0"))
                        .timeout(java.time.Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(400, invalidPage.statusCode(), invalidPage.body());
                assertEquals("Invalid request parameters", JsonParser.parseString(invalidPage.body()).getAsJsonObject().get("error").getAsString());
                assertFalse(invalidPage.body().contains("PL/pgSQL"), invalidPage.body());
                statement.execute("INSERT INTO items VALUES(4,1,false,NULL)");
                var afterInsert = get(client, pageUrl + "?page=2&page_size=2");
                assertEquals(4, afterInsert.getAsJsonObject("pagination").get("total_items").getAsInt());
                assertEquals(2, afterInsert.getAsJsonArray("data").size());
                assertEquals(4, afterInsert.getAsJsonArray("data").get(1).getAsJsonObject().get("id").getAsInt());
                statement.execute("UPDATE items SET gone=true,gone_at=now() WHERE id=1 AND part=1");
                var afterDelete = get(client, pageUrl + "?page=1&page_size=2");
                assertEquals(3, afterDelete.getAsJsonObject("pagination").get("total_items").getAsInt());
                assertEquals(2, afterDelete.getAsJsonArray("data").get(0).getAsJsonObject().get("id").getAsInt());
                var pastEnd = get(client, pageUrl + "?page=3&page_size=2");
                assertEquals(0, pastEnd.getAsJsonArray("data").size());
                assertEquals(3, pastEnd.getAsJsonObject("pagination").get("total_items").getAsInt());
                statement.execute(com.everyarrow.utilities.templates.providers.postgres.procedures.insert.InsertProvider
                        .generateActiveInsert(MetadataUtils.getTableMetadata(setup, schema, "items"), "items", "gone", "gone_at"));
                var insertDef = new ServiceCallDefinition();
                insertDef.setServiceType("tests.generated.insert");
                insertDef.setDbDatabase(address.getPath().substring(1));
                insertDef.setDbSchema(schema);
                insertDef.setDbFunction("items_insert");
                insertDef.annotations = new ServiceCallDefinition.Annotations();
                insertDef.annotations.call = new ServiceCallDefinition.CallMeta();
                insertDef.annotations.call.open = true;
                var insertRoute = new ServiceCallDefinition.RestRouteMeta();
                insertRoute.method = "POST"; insertRoute.path = "/tests/generated-insert";
                insertDef.setRestRoute(insertRoute);
                harness.getEngine().getRegistry().register(insertDef.getServiceType(), new GenericProcessHandler(harness.getEngine()), insertDef);
                var inserted = client.send(HttpRequest.newBuilder(URI.create(harness.getBaseUrl() + insertRoute.path))
                        .timeout(java.time.Duration.ofSeconds(10)).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"id\":5,\"part\":1}"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, inserted.statusCode(), inserted.body());
                var insertedPage = get(client, pageUrl + "?filter.id=5");
                var insertedRow = insertedPage.getAsJsonArray("data").get(0).getAsJsonObject();
                assertFalse(insertedRow.get("gone").getAsBoolean());
                // The HTTP serializer omits null properties; verify the stored lifecycle value too.
                assertTrue(!insertedRow.has("gone_at") || insertedRow.get("gone_at").isJsonNull());
                try (var stored = statement.executeQuery("SELECT gone, gone_at FROM items WHERE id=5 AND part=1")) {
                    assertTrue(stored.next());
                    assertFalse(stored.getBoolean("gone"));
                    assertNull(stored.getTimestamp("gone_at"));
                }
                statement.execute("ALTER TABLE items ADD COLUMN label text");
                var batchInsert = client.send(HttpRequest.newBuilder(URI.create(harness.getBaseUrl() + insertRoute.path))
                        .timeout(java.time.Duration.ofSeconds(10)).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("[{\"id\":6,\"part\":1},{\"id\":7,\"part\":1}]"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, batchInsert.statusCode(), batchInsert.body());
                try (var stored = statement.executeQuery("SELECT count(*) FROM items WHERE id IN(6,7) AND NOT gone AND gone_at IS NULL")) {
                    assertTrue(stored.next()); assertEquals(2, stored.getInt(1));
                }
                var failedBatch = client.send(HttpRequest.newBuilder(URI.create(harness.getBaseUrl() + insertRoute.path))
                        .timeout(java.time.Duration.ofSeconds(10)).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("[{\"id\":8,\"part\":1},{\"id\":9,\"part\":999}]"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertTrue(failedBatch.statusCode() >= 400, failedBatch.body());
                try (var stored = statement.executeQuery("SELECT count(*) FROM items WHERE id IN(8,9)")) {
                    assertTrue(stored.next()); assertEquals(0, stored.getInt(1));
                }
                statement.execute("UPDATE items SET label='original'");
                statement.execute(com.everyarrow.utilities.templates.providers.postgres.procedures.update.UpdateProvider
                        .generatePatch(MetadataUtils.getTableMetadata(setup, schema, "items"), "items", "gone", "gone_at"));
                var updateDef = new ServiceCallDefinition();
                updateDef.setServiceType("tests.generated.update");
                updateDef.setDbDatabase(address.getPath().substring(1));
                updateDef.setDbSchema(schema);
                updateDef.setDbFunction("items_update");
                updateDef.annotations = new ServiceCallDefinition.Annotations();
                updateDef.annotations.call = new ServiceCallDefinition.CallMeta();
                updateDef.annotations.call.open = true;
                var updateRoute = new ServiceCallDefinition.RestRouteMeta();
                updateRoute.method = "PATCH"; updateRoute.path = "/tests/generated-update";
                updateDef.setRestRoute(updateRoute);
                harness.getEngine().getRegistry().register(updateDef.getServiceType(), new GenericProcessHandler(harness.getEngine()), updateDef);
                String updateUrl = harness.getBaseUrl() + updateRoute.path;
                var updated = patch(client, updateUrl, "{\"id\":5,\"part\":1,\"label\":\"changed\"}");
                assertEquals(200, updated.statusCode(), updated.body());
                try (var stored = statement.executeQuery("SELECT label FROM items WHERE id=5 AND part=1")) {
                    assertTrue(stored.next());
                    assertEquals("changed", stored.getString(1));
                }
                var rejected = patch(client, updateUrl, """
                        [{"id":5,"part":1,"label":"must roll back"},
                         {"id":1,"part":2,"label":"must remain deleted"}]
                        """);
                assertTrue(rejected.statusCode() >= 400, rejected.body());
                try (var stored = statement.executeQuery("SELECT id, label, gone FROM items WHERE (id=5 AND part=1) OR (id=1 AND part=2) ORDER BY id")) {
                    assertTrue(stored.next());
                    assertEquals("original", stored.getString("label"));
                    assertTrue(stored.getBoolean("gone"));
                    assertTrue(stored.next());
                    assertEquals("changed", stored.getString("label"));
                    assertFalse(stored.getBoolean("gone"));
                }
                statement.execute(com.everyarrow.utilities.templates.providers.postgres.procedures.delete.SoftDeleteProvider
                        .generate(MetadataUtils.getTableMetadata(setup, schema, "items"), "items",
                                new SoftDeletePolicy("gone", "gone_at"), List.of()));
                var deleteDef = new ServiceCallDefinition();
                deleteDef.setServiceType("tests.generated.delete");
                deleteDef.setDbDatabase(address.getPath().substring(1));
                deleteDef.setDbSchema(schema);
                deleteDef.setDbFunction("items_delete");
                deleteDef.annotations = new ServiceCallDefinition.Annotations();
                deleteDef.annotations.call = new ServiceCallDefinition.CallMeta();
                deleteDef.annotations.call.open = true;
                var deleteRoute = new ServiceCallDefinition.RestRouteMeta();
                deleteRoute.method = "DELETE"; deleteRoute.path = "/tests/generated-delete";
                deleteDef.setRestRoute(deleteRoute);
                harness.getEngine().getRegistry().register(deleteDef.getServiceType(), new GenericProcessHandler(harness.getEngine()), deleteDef);
                String deleteUrl = harness.getBaseUrl() + deleteRoute.path;
                var deleted = delete(client, deleteUrl, "{\"id\":5,\"part\":1}");
                assertEquals(200, deleted.statusCode(), deleted.body());
                assertEquals(1, JsonParser.parseString(deleted.body()).getAsJsonObject().get("affectedCount").getAsInt());
                java.sql.Timestamp deletionTime;
                try (var stored = statement.executeQuery("SELECT gone, gone_at FROM items WHERE id=5 AND part=1")) {
                    assertTrue(stored.next(), "Soft delete must retain the row");
                    assertTrue(stored.getBoolean("gone"));
                    deletionTime = stored.getTimestamp("gone_at");
                    assertNotNull(deletionTime);
                }
                assertEquals(0, get(client, pageUrl + "?filter.id=5").getAsJsonArray("data").size());
                var repeatedDelete = delete(client, deleteUrl, "{\"id\":5,\"part\":1}");
                assertEquals(200, repeatedDelete.statusCode(), repeatedDelete.body());
                assertEquals(0, JsonParser.parseString(repeatedDelete.body()).getAsJsonObject().get("affectedCount").getAsInt());
                var metadata = MetadataUtils.getTableMetadata(setup, schema, "items");
                statement.execute(com.everyarrow.utilities.templates.providers.postgres.procedures.select.SelectProvider
                        .generateSelectPage(metadata, schema, "items", "gone"));
                statement.execute(com.everyarrow.utilities.templates.providers.postgres.procedures.upsert.UpsertProvider
                        .generate(metadata, "items", "gone", "gone_at"));
                statement.execute(com.everyarrow.utilities.templates.providers.postgres.procedures.update.UpdateListProvider
                        .generate(metadata, "items", new SoftDeletePolicy("gone", "gone_at")));
                String upsertUrl = registerGeneratedWrite(harness, address.getPath().substring(1), schema, "upsert", "POST");
                String listUrl = registerGeneratedWrite(harness, address.getPath().substring(1), schema, "update_list", "PATCH");
                for (String label : List.of("inserted", "updated")) {
                    var upserted = client.send(HttpRequest.newBuilder(URI.create(upsertUrl))
                            .timeout(java.time.Duration.ofSeconds(10)).header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"id\":10,\"part\":1,\"label\":\"" + label + "\"}"))
                            .build(), HttpResponse.BodyHandlers.ofString());
                    assertEquals(200, upserted.statusCode(), upserted.body());
                    assertEquals(label, get(client, pageUrl + "?filter.id=10").getAsJsonArray("data").get(0).getAsJsonObject().get("label").getAsString());
                }
                var listResponse = patch(client, listUrl,
                        "{\"ids\":[{\"id\":10,\"part\":1},{\"id\":5,\"part\":1},{\"id\":99,\"part\":1}],\"changes\":{\"label\":\"listed\"}}");
                assertEquals(200, listResponse.statusCode(), listResponse.body());
                var listResult = JsonParser.parseString(listResponse.body()).getAsJsonObject();
                assertEquals(3, listResult.get("requestedCount").getAsInt());
                assertEquals(1, listResult.get("affectedCount").getAsInt());
                assertEquals(JsonParser.parseString("[{\"id\":5,\"part\":1},{\"id\":99,\"part\":1}]"), listResult.get("unmatchedKeys"));
                var restoreAttempt = client.send(HttpRequest.newBuilder(URI.create(upsertUrl))
                        .timeout(java.time.Duration.ofSeconds(10)).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"id\":5,\"part\":1,\"label\":\"must not restore\"}"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertTrue(restoreAttempt.statusCode() >= 400, restoreAttempt.body());
                try (var stored = statement.executeQuery("SELECT gone_at FROM items WHERE id=5 AND part=1")) {
                    assertTrue(stored.next());
                    assertEquals(deletionTime, stored.getTimestamp(1));
                }
            } finally {
                ConnectionPool.closeAll();
                previous.forEach(Environment::put);
                statement.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }

    private static String registerGeneratedWrite(EngineHarness harness, String database, String schema, String action, String method) {
        var definition = new ServiceCallDefinition();
        definition.setServiceType("tests.generated." + action);
        definition.setDbDatabase(database); definition.setDbSchema(schema); definition.setDbFunction("items_" + action);
        definition.annotations = new ServiceCallDefinition.Annotations();
        definition.annotations.call = new ServiceCallDefinition.CallMeta();
        definition.annotations.call.open = true;
        var route = new ServiceCallDefinition.RestRouteMeta();
        route.method = method; route.path = "/tests/generated-" + action;
        definition.setRestRoute(route);
        harness.getEngine().getRegistry().register(definition.getServiceType(), new GenericProcessHandler(harness.getEngine()), definition);
        return harness.getBaseUrl() + route.path;
    }

    private static com.google.gson.JsonObject get(HttpClient client, String url) throws Exception {
        var response = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(10))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static HttpResponse<String> patch(HttpClient client, String url, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> delete(HttpClient client, String url, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .method("DELETE", HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
