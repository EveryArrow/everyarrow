package com.everyarrow.eventengine.plugins.healthmonitor;

import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthIncidentTracker.OpenIncident;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthIncidentTracker.RecoveryEvent;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthSnapshot.HealthCheckState;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthSnapshot.PluginState;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

final class PluginHealthSlackFormatter {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneOffset.UTC);

    String formatFailure(OpenIncident incident, String environmentLabel, String hostLabel, Instant observedAt) {
        StringBuilder message = new StringBuilder();
        message.append("*Plugin health alert*\n");
        appendContext(message, environmentLabel, hostLabel, observedAt);
        appendPluginSummary(message, incident.currentState(), incident.firstSeenAt(), incident.lastSeenAt());
        return message.toString();
    }

    String formatRecovery(RecoveryEvent recovery, String environmentLabel, String hostLabel, Instant observedAt) {
        StringBuilder message = new StringBuilder();
        message.append("*Plugin health recovered*\n");
        appendContext(message, environmentLabel, hostLabel, observedAt);
        PluginState recovered = recovery.currentState();
        if (recovered == null) {
            recovered = recovery.incident().currentState();
        }
        appendLine(message, "Plugin", recovery.incident().pluginId());
        appendLine(message, "Status", recovered.status().name());
        appendLine(message, "Quarantined", yesNo(recovered.quarantined()));
        appendLine(message, "Restart required", yesNo(recovered.restartRequired()));
        appendLine(message, "First seen", formatInstant(recovery.incident().firstSeenAt()));
        appendLine(message, "Recovered at", formatInstant(recovery.recoveredAt()));
        appendChecks(message, "Last known non-UP checks", recovery.incident().currentState().nonUpChecks());
        return message.toString();
    }

    String formatDigest(List<OpenIncident> incidents, String environmentLabel, String hostLabel, Instant observedAt) {
        StringBuilder message = new StringBuilder();
        message.append("*Plugin health digest*\n");
        appendContext(message, environmentLabel, hostLabel, observedAt);
        appendLine(message, "Open incidents", Integer.toString(incidents.size()));
        for (OpenIncident incident : incidents) {
            PluginState state = incident.currentState();
            message.append("\n");
            appendLine(message, "Plugin", incident.pluginId());
            appendLine(message, "Status", state.status().name());
            appendLine(message, "Quarantined", yesNo(state.quarantined()));
            appendLine(message, "Restart required", yesNo(state.restartRequired()));
            appendLine(message, "First seen", formatInstant(incident.firstSeenAt()));
            appendLine(message, "Last seen", formatInstant(incident.lastSeenAt()));
            appendChecks(message, "Non-UP checks", state.nonUpChecks());
        }
        return message.toString();
    }

    private void appendContext(StringBuilder message, String environmentLabel, String hostLabel, Instant observedAt) {
        appendLine(message, "Environment", environmentLabel);
        appendLine(message, "Host", hostLabel);
        appendLine(message, "Observed at", formatInstant(observedAt));
    }

    private void appendPluginSummary(StringBuilder message,
                                     PluginState state,
                                     Instant firstSeenAt,
                                     Instant lastSeenAt) {
        appendLine(message, "Plugin", state.pluginId());
        appendLine(message, "Status", state.status().name());
        appendLine(message, "Quarantined", yesNo(state.quarantined()));
        appendLine(message, "Restart required", yesNo(state.restartRequired()));
        appendLine(message, "First seen", formatInstant(firstSeenAt));
        appendLine(message, "Last seen", formatInstant(lastSeenAt));
        appendChecks(message, "Non-UP checks", state.nonUpChecks());
    }

    private void appendChecks(StringBuilder message, String label, List<HealthCheckState> checks) {
        if (checks == null || checks.isEmpty()) {
            appendLine(message, label, "none");
            return;
        }
        message.append("*").append(label).append(":*\n");
        for (HealthCheckState check : checks) {
            PluginHealthResult.Status status = check.status();
            message.append("- ")
                    .append(check.name())
                    .append(" [")
                    .append(status.name())
                    .append("]");
            if (check.message() != null && !check.message().isBlank()) {
                message.append(" - ").append(check.message());
            }
            message.append("\n");
        }
    }

    private void appendLine(StringBuilder message, String label, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        message.append("*").append(label).append(":* ").append(value).append("\n");
    }

    private String yesNo(boolean value) {
        return value ? "yes" : "no";
    }

    private String formatInstant(Instant instant) {
        return instant == null ? "n/a" : TIME_FORMAT.format(instant);
    }
}
