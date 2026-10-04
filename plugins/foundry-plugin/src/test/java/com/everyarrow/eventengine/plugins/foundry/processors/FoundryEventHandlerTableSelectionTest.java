package com.everyarrow.eventengine.plugins.foundry.processors;

import com.google.gson.JsonArray;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FoundryEventHandlerTableSelectionTest {
    @Test
    void resolvesLiteralUnderscoresAgainstPostgresMetadata() throws Exception {
        String url = System.getenv("FOUNDRY_TEST_JDBC_URL");
        org.junit.jupiter.api.Assumptions.assumeTrue(url != null && !url.isBlank());
        var properties = new java.util.Properties();
        properties.setProperty("user", System.getenv("FOUNDRY_TEST_DB_USER"));
        properties.setProperty("password", System.getenv("FOUNDRY_TEST_DB_PASSWORD"));
        String schema = "foundry_names_" + java.util.UUID.randomUUID().toString().replace("-", "");
        String name = "item_" + java.util.UUID.randomUUID().toString().replace("-", "");
        try (var connection = java.sql.DriverManager.getConnection(url, properties)) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("CREATE SCHEMA " + schema);
                statement.execute("CREATE TABLE " + schema + "." + name.replace('_', 'x') + " (id integer)");
                var selected = new JsonArray();
                selected.add(name);
                assertThrows(IllegalArgumentException.class,
                        () -> FoundryEventHandler.resolveSelectedTables(connection, schema, selected));
                statement.execute("CREATE TABLE " + schema + "." + name + " (id integer)");
                assertEquals(List.of(new com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableSelection.SelectedTable(schema, name)),
                        FoundryEventHandler.resolveSelectedTables(connection, schema, selected));
                var qualified = new JsonArray();
                qualified.add(schema + "." + name);
                assertEquals(List.of(new com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableSelection.SelectedTable(schema, name)),
                        FoundryEventHandler.resolveSelectedTables(connection, "public", qualified));
                var missing = new JsonArray();
                missing.add(schema + ".missing_table");
                assertThrows(IllegalArgumentException.class,
                        () -> FoundryEventHandler.resolveSelectedTables(connection, schema, missing));
                var wrongSchema = new JsonArray();
                wrongSchema.add("missing_schema." + name);
                assertThrows(IllegalArgumentException.class,
                        () -> FoundryEventHandler.resolveSelectedTables(connection, schema, wrongSchema));
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    void rejectsEmptySelectionForConnectionBackedProject() {
        assertThrows(
                IllegalArgumentException.class,
                () -> FoundryEventHandler.requireExplicitConnectionTableSelection(null, new JsonArray()));
        assertThrows(
                IllegalArgumentException.class,
                () -> FoundryEventHandler.requireExplicitConnectionTableSelection(null, null));
    }

    @Test
    void permitsExplicitConnectionSelectionAndModelBackedExpansion() {
        JsonArray selectedTables = new JsonArray();
        selectedTables.add("sales.customer");

        assertDoesNotThrow(
                () -> FoundryEventHandler.requireExplicitConnectionTableSelection(null, selectedTables));
        assertDoesNotThrow(
                () -> FoundryEventHandler.requireExplicitConnectionTableSelection("model-id", new JsonArray()));
    }

    @Test
    void requiresCanonicalDatabaseConnectorType() {
        assertDoesNotThrow(() -> FoundryEventHandler.requireDatabaseServerType("Database"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FoundryEventHandler.requireDatabaseServerType("File"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FoundryEventHandler.requireDatabaseServerType(null));
    }

}
