/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityProviderRegistry;
import com.everyarrow.eventengine.core.security.SecurityDecisionCache;
import com.everyarrow.eventengine.core.services.plugins.EnginePluginContextImpl;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityPlatformPluginTest {

    @Test
    void preStartInstallsProvidersAndStopRestoresFailClosedCore() throws Exception {
        Engine engine = new Engine(Files.createTempDirectory("ea-security-platform-test").toFile());
        SecurityProviderRegistry providers = new SecurityProviderRegistry();
        EnginePluginContextImpl context = new EnginePluginContextImpl();
        context.registerService(Engine.class, engine);
        context.registerService(SecurityDecisionCache.class, engine.getSecurityDecisionCache());
        context.registerService(SecurityProviderRegistry.class, providers);

        SecurityPlatformPlugin plugin = new SecurityPlatformPlugin();
        plugin.onPreStart(context);
        assertTrue(providers.isInstalled());

        plugin.onStop();
        assertFalse(providers.isInstalled());
    }

    @Test
    void manifestOwnsInternalSecurityRegistryResource() throws Exception {
        JsonObject manifest = readResource("META-INF/everyarrow/plugin.json");
        JsonObject plugin = manifest.getAsJsonObject("plugin");

        assertEquals("security", plugin.get("id").getAsString());
        assertTrue(plugin.getAsJsonArray("registryResources").asList().stream()
                .anyMatch(resource -> "META-INF/everyarrow/security/access-control.json"
                        .equals(resource.getAsString())));
        readResource("META-INF/everyarrow/security/access-control.json");
    }

    private static JsonObject readResource(String path) throws Exception {
        try (var stream = SecurityPlatformPluginTest.class.getClassLoader().getResourceAsStream(path)) {
            assertTrue(stream != null, "Missing classpath resource " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
