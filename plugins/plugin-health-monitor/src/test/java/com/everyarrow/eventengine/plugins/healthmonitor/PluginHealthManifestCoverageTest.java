package com.everyarrow.eventengine.plugins.healthmonitor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginHealthManifestCoverageTest {

    @Test
    void selectedPluginManifestsDeclareHealthContracts() throws Exception {
        for (Path manifest : manifests()) {
            assertTrue(Files.isRegularFile(manifest), "Missing selected plugin manifest: " + manifest);
            JsonObject root = JsonParser.parseString(Files.readString(manifest)).getAsJsonObject();
            JsonObject plugin = root.getAsJsonObject("plugin");
            assertTrue(plugin.has("health"), "Missing health contract: " + manifest);
            assertTrue(plugin.getAsJsonObject("health").has("requiredServices"), "Missing requiredServices: " + manifest);
            assertTrue(plugin.getAsJsonObject("health").has("requiredConfig"), "Missing requiredConfig: " + manifest);
            assertTrue(plugin.getAsJsonObject("health").get("requiredServices").isJsonArray(), "requiredServices must be an array: " + manifest);
            assertTrue(plugin.getAsJsonObject("health").get("requiredConfig").isJsonArray(), "requiredConfig must be an array: " + manifest);
        }
    }

    @Test
    void targetedHealthContractsContainExpectedKeys() throws Exception {
        Map<String, JsonObject> plugins = readSelectedPlugins();
        JsonObject consolePlugin = plugins.get("everyarrow-console");
        if (consolePlugin != null) {
            assertTrue(contains(consolePlugin.getAsJsonObject("health").getAsJsonArray("requiredConfig"), "JMS_BROKER_URL"));
            assertTrue(contains(consolePlugin.getAsJsonObject("health").getAsJsonArray("requiredServices"),
                    "perch.telemetry.get_instrument_executions"));
        }
        JsonObject monitor = plugins.get("plugin-health-monitor");
        assertTrue(monitor != null, "The selected health contracts must include this monitor");
        assertTrue(monitor.getAsJsonObject("health").getAsJsonArray("requiredConfig").isEmpty(),
                "Plugin health monitor Slack alerts should be optional for local combined startup");
    }

    private List<Path> manifests() throws Exception {
        String configuredPaths = System.getProperty("everyarrow.health.contractManifests");
        List<Path> manifests = new ArrayList<>();
        if (configuredPaths != null) {
            for (String value : configuredPaths.split(",", -1)) {
                assertFalse(value.isBlank(), "Selected manifest paths must not be blank");
                manifests.add(Path.of(value));
            }
        } else {
            Path repositoryRoot = Path.of("").toAbsolutePath().normalize().getParent().getParent();
            Path surfacePath = repositoryRoot.resolve("builds/event-manager-surfaces/everyarrow-public.json");
            JsonObject surface = JsonParser.parseString(Files.readString(surfacePath)).getAsJsonObject();
            for (var entry : surface.getAsJsonArray("plugins")) {
                Path source = Path.of(entry.getAsJsonObject().get("source").getAsString());
                assertTrue(source.getNameCount() > 1 && source.getName(0).equals(Path.of("plugins")),
                        "Surface plugin source must belong to this repository: " + source);
                Path manifest = repositoryRoot.resolve(source)
                        .resolve("src/main/resources/META-INF/everyarrow/plugin.json").normalize();
                assertTrue(manifest.startsWith(repositoryRoot), "Plugin manifest must remain inside the repository");
                manifests.add(manifest);
            }
        }
        assertFalse(manifests.isEmpty(), "No plugin health contracts were selected");
        return manifests;
    }

    private Map<String, JsonObject> readSelectedPlugins() throws Exception {
        Map<String, JsonObject> plugins = new LinkedHashMap<>();
        for (Path manifest : manifests()) {
            JsonObject plugin = JsonParser.parseString(Files.readString(manifest)).getAsJsonObject().getAsJsonObject("plugin");
            String id = plugin.get("id").getAsString();
            assertFalse(plugins.containsKey(id), "Duplicate selected plugin id: " + id);
            plugins.put(id, plugin);
        }
        return plugins;
    }

    private boolean contains(JsonArray array, String expected) {
        return array.asList().stream().anyMatch(element -> expected.equals(element.getAsString()));
    }
}
