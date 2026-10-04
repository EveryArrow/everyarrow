package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.core.services.registry.JsonServiceRegistrySyncServiceImpl;
import com.everyarrow.eventengine.core.services.registry.ServiceRegistry;
import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class FoundryActiveRegistryPublisherTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedPublicationRestoresFilesAndActiveRoutes(boolean renamed, @TempDir Path directory) throws Exception {
        var registry = new ServiceRegistry();
        var sync = new JsonServiceRegistrySyncServiceImpl(null, registry);
        Path oldFile = directory.resolve("service_registry_old.json");
        Path target = renamed ? directory.resolve("service_registry_new.json") : oldFile;
        FoundryJsonServiceRegistryWriter.write(oldFile, List.of(endpoint("old")));
        byte[] oldBytes = Files.readAllBytes(oldFile);
        sync.reloadFile(oldFile);
        assertThrows(IllegalStateException.class, () -> FoundryActiveRegistryPublisher.publish(
                target, "[invalid json", List.of(oldFile), sync::reloadFile));
        assertArrayEquals(oldBytes, Files.readAllBytes(oldFile));
        assertNotNull(registry.findRestRoute("POST", "/old"));
        if (renamed) assertFalse(Files.exists(target));

        Path generated = directory.resolve("generated.json");
        FoundryJsonServiceRegistryWriter.write(generated, List.of(endpoint("new")));
        var commitFailure = new java.sql.SQLException("Activation metadata commit failed");
        assertSame(commitFailure, assertThrows(java.sql.SQLException.class, () ->
                FoundryActiveRegistryPublisher.publish(target, Files.readString(generated),
                        List.of(oldFile), sync::reloadFile, () -> {
                            assertNotNull(registry.findRestRoute("POST", "/new"));
                            throw commitFailure;
                        })));
        assertArrayEquals(oldBytes, Files.readAllBytes(oldFile));
        assertNotNull(registry.findRestRoute("POST", "/old"));
        assertNull(registry.findRestRoute("POST", "/new"));
        if (renamed) assertFalse(Files.exists(target));
        FoundryActiveRegistryPublisher.publish(target, Files.readString(generated), List.of(oldFile), sync::reloadFile);
        assertNull(registry.findRestRoute("POST", "/old"));
        assertNotNull(registry.findRestRoute("POST", "/new"));
        assertEquals(Files.readString(generated), Files.readString(target));
        if (renamed) assertFalse(Files.exists(oldFile));
    }

    private DbDiscoveredService endpoint(String name) {
        var annotations = new ServiceCallDefinition.Annotations();
        annotations.call = new ServiceCallDefinition.CallMeta();
        annotations.call.applicationKey = "TESTS";
        annotations.secured = new ServiceCallDefinition.SecuredMeta();
        annotations.secured.roles = List.of("system");
        annotations.secured.scopes = List.of("tests:execute");
        return new DbDiscoveredService("test", "public", name, "test.public." + name,
                "POST", "/" + name, name, null, "json", annotations);
    }
}
