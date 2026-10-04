package com.everyarrow.eventengine.plugins.healthmonitor;

import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthIncidentTracker.OpenIncident;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthIncidentTracker.RecoveryEvent;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthSnapshot.HealthCheckState;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthSnapshot.PluginState;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginHealthSlackFormatterTest {

    private final PluginHealthSlackFormatter formatter = new PluginHealthSlackFormatter();

    @Test
    void formatsSinglePluginFailure() {
        PluginState state = state("everyarrow-console", PluginHealthResult.Status.DOWN, true, true);
        OpenIncident incident = new OpenIncidentFixture("everyarrow-console", state).incident();

        String message = formatter.formatFailure(incident, "dev", "New-Monolith", Instant.parse("2026-06-30T10:00:00Z"));

        assertTrue(message.contains("*Plugin health alert*"));
        assertTrue(message.contains("everyarrow-console"));
        assertTrue(message.contains("Restart required"));
        assertTrue(message.contains("backend"));
    }

    @Test
    void formatsRecovery() {
        PluginState previous = state("dittoe-swarm-controller", PluginHealthResult.Status.DOWN, true, false);
        PluginState current = state("dittoe-swarm-controller", PluginHealthResult.Status.WARN, false, false);
        OpenIncident incident = new OpenIncidentFixture("dittoe-swarm-controller", previous).incident();

        String message = formatter.formatRecovery(
                new RecoveryEvent(incident, current, Instant.parse("2026-06-30T10:15:00Z")),
                "dev",
                "New-Monolith",
                Instant.parse("2026-06-30T10:15:00Z"));

        assertTrue(message.contains("*Plugin health recovered*"));
        assertTrue(message.contains("dittoe-swarm-controller"));
        assertTrue(message.contains("WARN"));
    }

    @Test
    void formatsDigestForMultipleIncidents() {
        OpenIncident console = new OpenIncidentFixture(
                "everyarrow-console",
                state("everyarrow-console", PluginHealthResult.Status.DOWN, true, false)).incident();
        OpenIncident swarm = new OpenIncidentFixture(
                "dittoe-swarm-controller",
                state("dittoe-swarm-controller", PluginHealthResult.Status.DOWN, false, true)).incident();

        String message = formatter.formatDigest(
                List.of(console, swarm),
                "dev",
                "New-Monolith",
                Instant.parse("2026-06-30T10:30:00Z"));

        assertTrue(message.contains("*Plugin health digest*"));
        assertTrue(message.contains("Open incidents"));
        assertTrue(message.contains("everyarrow-console"));
        assertTrue(message.contains("dittoe-swarm-controller"));
    }

    private PluginState state(String pluginId, PluginHealthResult.Status status, boolean quarantined, boolean restartRequired) {
        return new PluginState(
                pluginId,
                status,
                quarantined,
                restartRequired,
                List.of(new HealthCheckState("backend", status, status == PluginHealthResult.Status.UP ? "ok" : "failed")));
    }

    private static final class OpenIncidentFixture {
        private final OpenIncident incident;

        private OpenIncidentFixture(String pluginId, PluginState state) {
            incident = new PluginHealthIncidentTracker.OpenIncident(
                    pluginId,
                    Instant.parse("2026-06-30T10:00:00Z"),
                    Instant.parse("2026-06-30T10:05:00Z"),
                    state,
                    true);
        }

        private OpenIncident incident() {
            return incident;
        }
    }
}
