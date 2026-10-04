package com.everyarrow.eventengine.plugins.console.domain;

import org.everyarrow.dittoe.schema.Resource;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.UpsertOnConflictStrategy.UPSERT_CONFLICT_CONSTRAINT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SetupOrchestrationTest {
    private static final String POSTGRES_UPSERT_STRATEGY =
            "com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.UpsertOnConflictStrategy";
    private static final String JDBC_INSERT_STRATEGY =
            "com.everyarrow.dittoe.io.database.servers.jdbc.writer.strategy.InsertStrategy";

    @Test
    void usesInsertForKeylessPostgresResource() {
        Resource resource = resource("order_summary");
        Map<String, String> properties = new HashMap<>();

        SetupOrchestration.ensureCompatiblePostgresWriteStrategy(resource, properties, null);

        assertEquals(JDBC_INSERT_STRATEGY, resource.getStrategy());
        assertFalse(properties.containsKey(UPSERT_CONFLICT_CONSTRAINT));
    }

    @Test
    void retainsUpsertAndAddsConstraintForKeyedPostgresResource() {
        Resource resource = resource("categories");
        Map<String, String> properties = new HashMap<>();

        SetupOrchestration.ensureCompatiblePostgresWriteStrategy(resource, properties, "category_id");

        assertEquals(POSTGRES_UPSERT_STRATEGY, resource.getStrategy());
        assertEquals("categories_pkey", properties.get(UPSERT_CONFLICT_CONSTRAINT));
    }

    @Test
    void retainsExplicitPostgresConflictConstraint() {
        Resource resource = resource("customers");
        Map<String, String> properties = new HashMap<>();
        properties.put(UPSERT_CONFLICT_CONSTRAINT, "customers_external_id_key");

        SetupOrchestration.ensureCompatiblePostgresWriteStrategy(resource, properties, null);

        assertEquals(POSTGRES_UPSERT_STRATEGY, resource.getStrategy());
        assertEquals("customers_external_id_key", properties.get(UPSERT_CONFLICT_CONSTRAINT));
    }

    private static Resource resource(String name) {
        Resource resource = new Resource();
        resource.setResourceName(name);
        resource.setStrategy(POSTGRES_UPSERT_STRATEGY);
        return resource;
    }
}
