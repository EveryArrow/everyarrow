package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class FoundryReadableRoutesTest {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory;

    @Test
    void generatedContractRegistryAndPostmanAgreeOnReadableRoutes() throws Exception {
        var metadata = new com.everyarrow.utilities.db.MetadataUtils.TableMetadata(
                List.of("id", "parent"), List.of("id"), Map.of("id", "integer", "parent", "integer"), Map.of());
        var schemas = FoundryRequestSchemaGenerator.generate("public", "customer", metadata,
                List.of("select_all", "select_one", "insert", "update", "hard_delete"), List.of());
        var endpoints = schemas.entrySet().stream().map(entry -> {
            String function = entry.getKey().substring("public.".length());
            return new DbDiscoveredService("db", "public", function, "internal." + function,
                    FoundryDbScanner.inferHttpMethod(function, entry.getValue()), "/old", "", "", "json", null);
        }).toList();
        var routed = FoundryReadableRoutes.apply("Demo", "Sales", endpoints, schemas);
        var registryFile = directory.resolve("registry.json");
        FoundryJsonServiceRegistryWriter.write(registryFile, routed, schemas);
        var registry = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(registryFile)).getAsJsonArray();
        var collectionFile = directory.resolve("postman.json");
        FoundryPostmanCollectionGenerator.writeCollection(routed, collectionFile, schemas);
        var collection = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(collectionFile)).getAsJsonObject();
        for (var element : registry) {
            assertTrue(element.getAsJsonObject().get("routePath").getAsString().startsWith("/demo/sales/customer"));
        }
        for (var item : collection.getAsJsonArray("item")) {
            var request = item.getAsJsonObject().getAsJsonObject("request");
            assertTrue(request.getAsJsonObject("url").get("raw").getAsString().startsWith("{{baseUrl}}/demo/sales/customer"));
        }
        assertEquals(5, routed.size());
    }
    @Test
    void coversEveryApprovedActionWithoutExposingFunctionNames() {
        Map<String, String> suffixes = Map.ofEntries(
                Map.entry("insert", ""), Map.entry("update", ""), Map.entry("delete", ""),
                Map.entry("hard_delete", ""), Map.entry("select_all", ""), Map.entry("update_list", "/list"),
                Map.entry("upsert", "/upsert"), Map.entry("select_one", "/one"), Map.entry("select_many", "/many"),
                Map.entry("count", "/count"), Map.entry("exists", "/exists"),
                Map.entry("select_by_fk", "/by/tenant-code"), Map.entry("count_by_fk", "/count/by/tenant-code"));
        suffixes.forEach((action, suffix) -> {
            JsonObject contract = contract(action, "Order Line");
            JsonArray required = new JsonArray();
            required.add(action.equals("select_by_fk") ? "filter.tenant" : "tenant");
            required.add(action.equals("select_by_fk") ? "filter.code" : "code");
            contract.add("required", required);
            var result = FoundryReadableRoutes.apply("Demo", "Sales", List.of(endpoint("public", "fn")),
                    Map.of("public.fn", contract));
            assertEquals("/demo/sales/order-line" + suffix, result.get(0).routePath());
            assertEquals("fn", result.get(0).function());
        });
    }

    @Test
    void rejectsNormalizedTableAndRelationshipCollisionsAndMissingContracts() {
        assertThrows(IllegalArgumentException.class, () -> FoundryReadableRoutes.apply("demo", "sales",
                List.of(endpoint("a", "one"), endpoint("b", "two")),
                Map.of("a.one", contract("select_all", "Order_Line"), "b.two", contract("select_all", "order-line"))));
        assertThrows(IllegalArgumentException.class, () -> FoundryReadableRoutes.apply("demo", "sales",
                List.of(endpoint("a", "one"), endpoint("a", "two")),
                Map.of("a.one", contract("select_all", "items"), "a.two", contract("select_all", "items"))));
        assertThrows(IllegalArgumentException.class, () -> FoundryReadableRoutes.apply("demo", "sales",
                List.of(endpoint("a", "one")), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> FoundryReadableRoutes.segment("..."));
        assertEquals("a-b", FoundryReadableRoutes.segment(" A_ B "));
    }

    private static JsonObject contract(String action, String table) {
        JsonObject contract = new JsonObject();
        contract.addProperty("x-foundry-operation", action);
        contract.addProperty("x-foundry-table", table);
        return contract;
    }

    private static DbDiscoveredService endpoint(String schema, String function) {
        return new DbDiscoveredService("database", schema, function, "internal", "GET", "/old",
                "description", "definition", "json", null);
    }
}
