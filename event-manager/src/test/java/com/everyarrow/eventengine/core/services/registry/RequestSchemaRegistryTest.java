package com.everyarrow.eventengine.core.services.registry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import static org.junit.jupiter.api.Assertions.*;

class RequestSchemaRegistryTest {
    @TempDir Path directory;

    @Test
    void generatedSchemaSurvivesRegistryProjectionAndDatabaseRowReload() throws Exception {
        var schema = JsonParser.parseString("{\"type\":\"object\",\"properties\":{\"ids\":{\"type\":\"array\",\"items\":{\"type\":\"integer\"}}}}").getAsJsonObject();
        var entry = entry();
        entry.add("requestSchema", schema);
        var binding = new JsonObject();
        binding.addProperty("databaseConnection", "trusted-connection");
        entry.add("annotations", binding);
        Path registry = directory.resolve("registry.json");
        Files.writeString(registry, "[" + entry + "]");
        var definition = JsonServiceRegistryLoader.loadRequiredFromFile(registry.toString()).get(0);
        assertEquals(schema, definition.getAnnotations().requestSchema);
        assertEquals("trusted-connection", definition.getAnnotations().databaseConnection);
        var projection = DbServiceRegistryProjection.from(definition, "test").orElseThrow();
        assertEquals(schema, JsonParser.parseString(projection.annotationsJson()).getAsJsonObject().get("requestSchema"));

        var row = new JsonObject();
        row.addProperty("service_type", "db.public.lookup"); row.addProperty("database_name", "db");
        row.addProperty("schema_name", "public"); row.addProperty("function_name", "lookup");
        row.addProperty("json_type", "json"); row.addProperty("annotations", projection.annotationsJson());
        var firstRow = new java.util.concurrent.atomic.AtomicBoolean(true);
        ResultSet results = proxy(ResultSet.class, (object, method, args) -> switch (method.getName()) {
            case "next" -> firstRow.getAndSet(false);
            case "getString" -> "[" + row + "]";
            default -> null;
        });
        PreparedStatement statement = proxy(PreparedStatement.class, (object, method, args) ->
                method.getName().equals("executeQuery") ? results : null);
        Connection connection = proxy(Connection.class, (object, method, args) ->
                method.getName().equals("prepareStatement") ? statement : null);
        assertEquals(schema, DbServiceRegistryLoader.loadAllFromMetaDb(connection).get(0).getAnnotations().requestSchema);
        firstRow.set(true);
        assertEquals("trusted-connection", DbServiceRegistryLoader.loadAllFromMetaDb(connection).get(0).getAnnotations().databaseConnection);
    }

    @Test
    void conflictingOrMalformedSchemasAreRejected() throws Exception {
        var entry = entry();
        entry.add("requestSchema", JsonParser.parseString("{\"type\":\"object\"}"));
        var annotations = new JsonObject();
        annotations.add("requestSchema", JsonParser.parseString("{\"type\":\"array\"}"));
        entry.add("annotations", annotations);
        Path registry = directory.resolve("bad.json");
        Files.writeString(registry, "[" + entry + "]");
        assertThrows(IllegalStateException.class, () -> JsonServiceRegistryLoader.loadRequiredFromFile(registry.toString()));
        entry.remove("annotations"); entry.addProperty("requestSchema", "invalid");
        Files.writeString(registry, "[" + entry + "]");
        assertThrows(IllegalStateException.class, () -> JsonServiceRegistryLoader.loadRequiredFromFile(registry.toString()));
    }

    private static JsonObject entry() {
        return JsonParser.parseString("{\"database\":\"db\",\"schema\":\"public\",\"function\":\"lookup\",\"serviceType\":\"db.public.lookup\",\"jsonType\":\"json\"}").getAsJsonObject();
    }

    private static <T> T proxy(Class<T> type, java.lang.reflect.InvocationHandler handler) {
        return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
