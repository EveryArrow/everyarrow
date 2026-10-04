package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class PostgresHelperPipelineIdTest {

    @Test
    void preservesSuppliedPipelineId() {
        JsonObject metadata = new JsonObject();
        String id = UUID.randomUUID().toString();
        metadata.addProperty("id", id);

        assertEquals(id, PostgresHelper.resolvePipelineId(metadata));
    }

    @Test
    void generatesPipelineIdWhenIdIsBlank() {
        JsonObject metadata = new JsonObject();
        metadata.addProperty("id", "  ");

        String id = PostgresHelper.resolvePipelineId(metadata);

        assertNotEquals("", id);
        assertEquals(id, UUID.fromString(id).toString());
    }

    @Test
    void generatesPipelineIdWhenIdIsMissing() {
        String id = PostgresHelper.resolvePipelineId(new JsonObject());

        assertEquals(id, UUID.fromString(id).toString());
    }
}
