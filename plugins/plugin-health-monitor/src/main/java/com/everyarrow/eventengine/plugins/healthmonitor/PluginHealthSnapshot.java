package com.everyarrow.eventengine.plugins.healthmonitor;

import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class PluginHealthSnapshot {

    private final Instant capturedAt;
    private final List<PluginState> plugins;
    private final Map<String, PluginState> byPluginId;
    private final Set<String> quarantinedPlugins;

    private PluginHealthSnapshot(Instant capturedAt,
                                 List<PluginState> plugins,
                                 Map<String, PluginState> byPluginId,
                                 Set<String> quarantinedPlugins) {
        this.capturedAt = capturedAt;
        this.plugins = List.copyOf(plugins);
        this.byPluginId = Map.copyOf(byPluginId);
        this.quarantinedPlugins = Set.copyOf(quarantinedPlugins);
    }

    static PluginHealthSnapshot from(JsonObject readiness, Instant capturedAt) {
        Set<String> quarantined = readStringSet(readiness == null ? null : readiness.getAsJsonArray("quarantinedPlugins"));
        List<PluginState> pluginStates = new ArrayList<>();
        Map<String, PluginState> byPluginId = new LinkedHashMap<>();

        JsonArray pluginHealth = readiness == null ? null : readiness.getAsJsonArray("pluginHealth");
        if (pluginHealth != null) {
            for (JsonElement element : pluginHealth) {
                if (!element.isJsonObject()) {
                    continue;
                }
                PluginState state = PluginState.from(element.getAsJsonObject(), quarantined);
                pluginStates.add(state);
                byPluginId.put(state.pluginId(), state);
            }
        }

        return new PluginHealthSnapshot(capturedAt, pluginStates, byPluginId, quarantined);
    }

    Instant capturedAt() {
        return capturedAt;
    }

    List<PluginState> plugins() {
        return plugins;
    }

    PluginState plugin(String pluginId) {
        return byPluginId.get(pluginId);
    }

    int downCount() {
        int count = 0;
        for (PluginState plugin : plugins) {
            if (plugin.status() == PluginHealthResult.Status.DOWN) {
                count++;
            }
        }
        return count;
    }

    int quarantinedCount() {
        return quarantinedPlugins.size();
    }

    private static Set<String> readStringSet(JsonArray array) {
        Set<String> values = new LinkedHashSet<>();
        if (array == null) {
            return values;
        }
        for (JsonElement element : array) {
            if (element != null && element.isJsonPrimitive()) {
                values.add(element.getAsString());
            }
        }
        return values;
    }

    record PluginState(
            String pluginId,
            PluginHealthResult.Status status,
            boolean quarantined,
            boolean restartRequired,
            List<HealthCheckState> checks) {

        static PluginState from(JsonObject json, Set<String> quarantinedPlugins) {
            String pluginId = text(json, "pluginId", "unknown-plugin");
            PluginHealthResult.Status status = parseStatus(text(json, "status", "DOWN"));
            boolean restartRequired = bool(json, "restartRequired");
            boolean quarantined = quarantinedPlugins.contains(pluginId);

            List<HealthCheckState> checks = new ArrayList<>();
            JsonArray checkArray = json == null ? null : json.getAsJsonArray("checks");
            if (checkArray != null) {
                for (JsonElement element : checkArray) {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    JsonObject check = element.getAsJsonObject();
                    checks.add(new HealthCheckState(
                            text(check, "name", "unknown-check"),
                            parseStatus(text(check, "status", "DOWN")),
                            text(check, "message", "")));
                }
            }

            return new PluginState(pluginId, status, quarantined, restartRequired, List.copyOf(checks));
        }

        List<HealthCheckState> nonUpChecks() {
            List<HealthCheckState> result = new ArrayList<>();
            for (HealthCheckState check : checks) {
                if (check.status() != PluginHealthResult.Status.UP) {
                    result.add(check);
                }
            }
            return result;
        }
    }

    record HealthCheckState(String name, PluginHealthResult.Status status, String message) {
    }

    private static PluginHealthResult.Status parseStatus(String value) {
        try {
            return PluginHealthResult.Status.valueOf(value == null ? "DOWN" : value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return PluginHealthResult.Status.DOWN;
        }
    }

    private static boolean bool(JsonObject json, String key) {
        return json != null
                && json.has(key)
                && !json.get(key).isJsonNull()
                && json.get(key).getAsBoolean();
    }

    private static String text(JsonObject json, String key, String fallback) {
        if (json == null || !json.has(key) || json.get(key).isJsonNull()) {
            return fallback;
        }
        String value = json.get(key).getAsString();
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
    }
}
