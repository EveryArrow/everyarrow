/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 *
 * Use is subject to the LICENSE file, including production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.tests.registry;

import com.everyarrow.eventengine.core.services.registry.JsonServiceRegistrySyncServiceImpl;
import com.everyarrow.eventengine.core.services.registry.JsonServiceRegistryWriter;
import com.everyarrow.eventengine.core.services.registry.ServiceRegistry;
import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.services.JsonServiceRegistrySyncService;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JsonServiceRegistrySyncServiceTest {

    @Test
    void reloadFileReplacesPriorEntriesForSameManagedFile() throws Exception {
        ServiceRegistry registry = new ServiceRegistry();
        JsonServiceRegistrySyncService service = new JsonServiceRegistrySyncServiceImpl(null, registry);

        Path file = Files.createTempFile("registry-reload-", ".json");
        JsonServiceRegistryWriter.write(file, List.of(new DbDiscoveredService(
                "catalog_db",
                "public",
                "create_alpha",
                "catalog_db.public.create_alpha",
                "POST",
                "/alpha",
                "create alpha",
                null,
                "json",
                securedTestAnnotations())));

        JsonServiceRegistrySyncService.ReloadResult first = service.reloadFile(file);
        assertEquals(1, first.loadedCount());
        assertNotNull(registry.findRestRoute("POST", "/alpha"));

        JsonServiceRegistryWriter.write(file, List.of(new DbDiscoveredService(
                "catalog_db",
                "public",
                "create_beta",
                "catalog_db.public.create_beta",
                "POST",
                "/beta",
                "create beta",
                null,
                "json",
                securedTestAnnotations())));

        JsonServiceRegistrySyncService.ReloadResult second = service.reloadFile(file);

        assertEquals(1, second.loadedCount());
        assertNull(registry.findRestRoute("POST", "/alpha"),
                "Old route from same managed file should be removed on reload");
        assertNotNull(registry.findRestRoute("POST", "/beta"));
    }

    @Test
    void invalidOrMissingReplacementPreservesRoutesUntilExplicitEmptyRegistry(
            @org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
        ServiceRegistry registry = new ServiceRegistry();
        JsonServiceRegistrySyncService service = new JsonServiceRegistrySyncServiceImpl(null, registry);
        Path file = directory.resolve("managed.json");
        JsonServiceRegistryWriter.write(file, List.of(new DbDiscoveredService(
                "catalog_db", "public", "create_alpha", "catalog_db.public.create_alpha",
                "POST", "/alpha", "create alpha", null, "json", securedTestAnnotations())));
        service.reloadFile(file);

        Files.writeString(file, "[invalid json");
        assertThrows(IllegalStateException.class, () -> service.reloadFile(file));
        assertNotNull(registry.findRestRoute("POST", "/alpha"));
        assertThrows(IllegalStateException.class, service::reloadManagedFiles,
                "A failed reload must retain the managed-file tracking state");

        for (String invalid : List.of("null", "{}", "42", "{\"services\":null}", "[null]")) {
            Files.writeString(file, invalid);
            assertThrows(IllegalStateException.class, () -> service.reloadFile(file), invalid);
            assertNotNull(registry.findRestRoute("POST", "/alpha"), invalid);
        }

        Files.delete(file);
        assertThrows(IllegalStateException.class, () -> service.reloadFile(file));
        assertNotNull(registry.findRestRoute("POST", "/alpha"));

        Files.writeString(file, "[]");
        assertEquals(0, service.reloadFile(file).loadedCount());
        assertNull(registry.findRestRoute("POST", "/alpha"));
    }

    @Test
    void lateRegistrationConflictPreservesCompletePreviousRegistry(
            @org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
        ServiceRegistry registry = new ServiceRegistry();
        JsonServiceRegistrySyncService service = new JsonServiceRegistrySyncServiceImpl(null, registry);
        Path managed = directory.resolve("managed.json");
        Path unrelated = directory.resolve("unrelated.json");
        JsonServiceRegistryWriter.write(managed, List.of(endpoint("old", "old", "/old")));
        JsonServiceRegistryWriter.write(unrelated, List.of(endpoint("owner", "shared", "/unrelated")));
        service.reloadFile(managed);
        service.reloadFile(unrelated);
        JsonServiceRegistryWriter.write(managed, List.of(
                endpoint("new", "new", "/new"), endpoint("conflict", "shared", "/conflict")));
        assertThrows(IllegalStateException.class, () -> service.reloadFile(managed));
        assertNotNull(registry.findRestRoute("POST", "/old"));
        assertNotNull(registry.findRestRoute("POST", "/unrelated"));
        assertNull(registry.findRestRoute("POST", "/new"));
        assertNull(registry.findRestRoute("POST", "/conflict"));
        Files.writeString(managed, "[]");
        service.reloadFile(managed);
        assertNull(registry.findRestRoute("POST", "/old"));
        assertNotNull(registry.findRestRoute("POST", "/unrelated"));
    }

    private DbDiscoveredService endpoint(String function, String type, String route) {
        return new DbDiscoveredService("catalog_db", "public", function, "catalog_db.public." + type,
                "POST", route, function, null, "json", securedTestAnnotations());
    }

    private ServiceCallDefinition.Annotations securedTestAnnotations() {
        ServiceCallDefinition.Annotations annotations = new ServiceCallDefinition.Annotations();
        annotations.call = new ServiceCallDefinition.CallMeta();
        annotations.call.applicationKey = "TESTS";
        annotations.secured = new ServiceCallDefinition.SecuredMeta();
        annotations.secured.roles = List.of("system");
        annotations.secured.scopes = List.of("tests:execute");
        return annotations;
    }
}
