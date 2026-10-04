package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class FoundrySecurityRegistryTest {
    @TempDir Path directory;

    @Test void generationWriterPreservesProtectedScopeAcrossRepeatedWrites() throws Exception {
        var annotations = new ServiceCallDefinition.Annotations();
        annotations.secured = new ServiceCallDefinition.SecuredMeta();
        annotations.secured.customerId = "00000000-0000-4000-8000-000000000001";
        annotations.secured.projectId = "00000000-0000-4000-8000-000000000002";
        var endpoint = new DbDiscoveredService("fixture", "public", "select_one", "foundry.fixture.public.select_one",
                "GET", "/fixture/one", "Fixture", null, "JSON", annotations);
        Path registry = directory.resolve("service_registry_db.json");
        for (int generation = 0; generation < 2; generation++) {
            FoundryJsonServiceRegistryWriter.write(registry, List.of(endpoint));
            var security = JsonParser.parseString(Files.readString(registry)).getAsJsonArray().get(0)
                    .getAsJsonObject().getAsJsonObject("annotations").getAsJsonObject("secured");
            assertFalse(security.get("isPublic").getAsBoolean());
            assertEquals(annotations.secured.customerId, security.get("customerId").getAsString());
            assertEquals(annotations.secured.projectId, security.get("projectId").getAsString());
        }
    }
}
