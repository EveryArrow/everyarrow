package com.everyarrow.eventengine.core.services.runtime;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.plugins.EnginePluginContextImpl;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.services.DatabaseConnectionResolver;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class BoundDatabaseServiceTest {
    @TempDir Path directory;

    @Test void trustedRegistryBindingCannotBeOverriddenByBusinessInput() throws Exception {
        var context = new EnginePluginContextImpl();
        DatabaseConnectionResolver resolver = (reference, database) -> { throw new AssertionError("Captured by helper"); };
        context.registerService(DatabaseConnectionResolver.class, resolver);
        Engine engine = new Engine(directory.toFile(),
                com.everyarrow.eventengine.core.credits.ExecutionCreditGateFactory.create(),
                scope -> { }, () -> "installation-1") {
            @Override public EnginePluginContext getPluginContext() { return context; }
        };
        var definition = definition();
        engine.getRegistry().register("bound", new GenericProcessHandler(), definition);
        var params = new JsonObject();
        params.addProperty("databaseConnection", "attacker");
        var postgres = new PostgresHelper() {
            @Override public JsonObject processBoundDbFunction(String reference, String database, String schema,
                    String function, String jsonType, JsonObject actual, DatabaseConnectionResolver actualResolver) {
                assertEquals("trusted", reference);
                assertEquals("selected", database);
                assertSame(params, actual);
                assertSame(resolver, actualResolver);
                return actual;
            }
        };
        assertSame(params, new GenericProcessHandler(engine, postgres).execute(params, "bound", "REST"));
    }

    @Test void missingResolverNeverFallsBackToPlatformDatabase() {
        Engine engine = com.everyarrow.eventengine.core.credits.TestCreditSupport.engine(directory.toFile());
        engine.getRegistry().register("bound", new GenericProcessHandler(), definition());
        assertThrows(IllegalStateException.class,
                () -> new GenericProcessHandler(engine).execute(new JsonObject(), "bound", "REST"));
    }

    private ServiceCallDefinition definition() {
        var annotations = new ServiceCallDefinition.Annotations();
        annotations.databaseConnection = "trusted";
        return ServiceCallDefinition.fromDb("bound", "selected", "public", "items_insert",
                "POST", "/items", "Insert", "json", annotations);
    }
}
