package com.everyarrow.eventengine.plugins.healthmonitor;

import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthIncidentTracker.PollOutcome;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthSnapshot.HealthCheckState;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthSnapshot.PluginState;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginHealthIncidentTrackerTest {

    @Test
    void firstDownSendsImmediateAlertOnlyUntilMarkedSent() {
        PluginHealthIncidentTracker tracker = new PluginHealthIncidentTracker(Duration.ofMinutes(30));
        Instant now = Instant.parse("2026-06-30T10:00:00Z");

        PollOutcome first = tracker.observe(snapshot(now, downPlugin("console")), now);
        assertEquals(1, first.pendingFailureAlerts().size());

        PollOutcome second = tracker.observe(snapshot(now.plusSeconds(60), downPlugin("console")), now.plusSeconds(60));
        assertEquals(1, second.pendingFailureAlerts().size());

        tracker.markFailureAlertSent("console");
        PollOutcome third = tracker.observe(snapshot(now.plusSeconds(120), downPlugin("console")), now.plusSeconds(120));
        assertTrue(third.pendingFailureAlerts().isEmpty());
    }

    @Test
    void recoverySendsResolvedAlert() {
        PluginHealthIncidentTracker tracker = new PluginHealthIncidentTracker(Duration.ofMinutes(30));
        Instant now = Instant.parse("2026-06-30T10:00:00Z");

        tracker.observe(snapshot(now, downPlugin("console")), now);
        tracker.markFailureAlertSent("console");

        PollOutcome recovery = tracker.observe(snapshot(now.plusSeconds(60), upPlugin("console")), now.plusSeconds(60));
        assertEquals(1, recovery.recoveries().size());
        assertEquals("console", recovery.recoveries().getFirst().incident().pluginId());
        assertEquals(PluginHealthResult.Status.UP, recovery.recoveries().getFirst().currentState().status());
    }

    @Test
    void digestIncludesOnlyStillOpenIncidents() {
        PluginHealthIncidentTracker tracker = new PluginHealthIncidentTracker(Duration.ofMinutes(5));
        Instant now = Instant.parse("2026-06-30T10:00:00Z");

        tracker.observe(snapshot(now, downPlugin("console")), now);
        tracker.markFailureAlertSent("console");
        tracker.observe(snapshot(now.plusSeconds(60), downPlugin("swarm")), now.plusSeconds(60));

        PollOutcome digestDue = tracker.observe(
                snapshot(now.plusSeconds(301), downPlugin("console"), downPlugin("swarm")),
                now.plusSeconds(301));
        assertEquals(2, digestDue.digestIncidents().size());

        tracker.markDigestSent(now.plusSeconds(301));
        PollOutcome afterRecovery = tracker.observe(
                snapshot(now.plusSeconds(360), upPlugin("console"), downPlugin("swarm")),
                now.plusSeconds(360));
        assertEquals(1, afterRecovery.recoveries().size());
        assertTrue(afterRecovery.digestIncidents().isEmpty());
    }

    private PluginHealthSnapshot snapshot(Instant capturedAt, PluginState... plugins) {
        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        com.google.gson.JsonArray health = new com.google.gson.JsonArray();
        for (PluginState plugin : plugins) {
            com.google.gson.JsonObject pluginJson = new com.google.gson.JsonObject();
            pluginJson.addProperty("pluginId", plugin.pluginId());
            pluginJson.addProperty("status", plugin.status().name());
            pluginJson.addProperty("restartRequired", plugin.restartRequired());
            com.google.gson.JsonArray checks = new com.google.gson.JsonArray();
            for (HealthCheckState check : plugin.checks()) {
                com.google.gson.JsonObject checkJson = new com.google.gson.JsonObject();
                checkJson.addProperty("name", check.name());
                checkJson.addProperty("status", check.status().name());
                checkJson.addProperty("message", check.message());
                checks.add(checkJson);
            }
            pluginJson.add("checks", checks);
            health.add(pluginJson);
        }
        json.add("pluginHealth", health);
        json.add("quarantinedPlugins", new com.google.gson.JsonArray());
        return PluginHealthSnapshot.from(json, capturedAt);
    }

    private PluginState downPlugin(String pluginId) {
        return new PluginState(
                pluginId,
                PluginHealthResult.Status.DOWN,
                true,
                false,
                List.of(new HealthCheckState("engine", PluginHealthResult.Status.DOWN, "missing")));
    }

    private PluginState upPlugin(String pluginId) {
        return new PluginState(
                pluginId,
                PluginHealthResult.Status.UP,
                false,
                false,
                List.of(new HealthCheckState("engine", PluginHealthResult.Status.UP, "ok")));
    }
}
