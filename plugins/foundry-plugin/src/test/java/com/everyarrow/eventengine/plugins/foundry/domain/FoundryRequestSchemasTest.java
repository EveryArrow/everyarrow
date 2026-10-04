package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FoundryRequestSchemasTest {

    @Test
    void extractsAndFindsSchemasWithoutMutatingRegistryEntries() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject entry = new JsonObject();
        entry.addProperty("schema", "sales");
        entry.addProperty("function", "orders_insert");
        entry.addProperty("serviceType", "foundry.orders.create");
        entry.add(FoundryRequestSchemas.REGISTRY_PROPERTY, schema);
        JsonArray registry = new JsonArray();
        registry.add(entry);

        Map<String, JsonObject> extracted = FoundryRequestSchemas.extract(registry);
        extracted.get("sales.orders_insert").addProperty("title", "changed copy");

        assertEquals("object", entry.getAsJsonObject("requestSchema").get("type").getAsString());
        assertEquals("object",
                FoundryRequestSchemas.findByServiceType(registry, "foundry.orders.create")
                        .get("type").getAsString());
        assertNull(FoundryRequestSchemas.findByServiceType(registry, "missing"));
    }
}
