package com.everyarrow.eventengine.plugins.healthmonitor;

import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthSnapshot.PluginState;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PluginHealthIncidentTracker {

    private final Duration digestInterval;
    private final Map<String, OpenIncident> openIncidents = new LinkedHashMap<>();
    private Instant lastDigestSentAt = Instant.EPOCH;

    PluginHealthIncidentTracker(Duration digestInterval) {
        this.digestInterval = digestInterval == null || digestInterval.isNegative() || digestInterval.isZero()
                ? Duration.ofMinutes(30)
                : digestInterval;
    }

    synchronized PollOutcome observe(PluginHealthSnapshot snapshot, Instant observedAt) {
        Map<String, PluginState> seen = new LinkedHashMap<>();
        List<OpenIncident> pendingFailureAlerts = new ArrayList<>();
        List<RecoveryEvent> recoveries = new ArrayList<>();

        for (PluginState plugin : snapshot.plugins()) {
            seen.put(plugin.pluginId(), plugin);
            if (plugin.status() != PluginHealthResult.Status.DOWN) {
                continue;
            }

            OpenIncident incident = openIncidents.computeIfAbsent(
                    plugin.pluginId(),
                    id -> new OpenIncident(id, observedAt, plugin));
            incident.update(plugin, observedAt);
            if (!incident.failureAlertSent()) {
                pendingFailureAlerts.add(incident.copy());
            }
        }

        List<String> resolvedPluginIds = new ArrayList<>();
        for (Map.Entry<String, OpenIncident> entry : openIncidents.entrySet()) {
            PluginState current = seen.get(entry.getKey());
            if (current != null && current.status() == PluginHealthResult.Status.DOWN) {
                continue;
            }
            resolvedPluginIds.add(entry.getKey());
            recoveries.add(new RecoveryEvent(entry.getValue().copy(), current, observedAt));
        }
        for (String pluginId : resolvedPluginIds) {
            openIncidents.remove(pluginId);
        }

        List<OpenIncident> digestIncidents = List.of();
        if (!openIncidents.isEmpty() && !observedAt.isBefore(lastDigestSentAt.plus(digestInterval))) {
            digestIncidents = openIncidents.values().stream()
                    .map(OpenIncident::copy)
                    .sorted(Comparator.comparing(OpenIncident::firstSeenAt))
                    .toList();
        }

        return new PollOutcome(List.copyOf(pendingFailureAlerts), List.copyOf(recoveries), digestIncidents);
    }

    synchronized void markFailureAlertSent(String pluginId) {
        OpenIncident incident = openIncidents.get(pluginId);
        if (incident != null) {
            incident.markFailureAlertSent();
        }
    }

    synchronized void markDigestSent(Instant sentAt) {
        lastDigestSentAt = sentAt;
    }

    record PollOutcome(List<OpenIncident> pendingFailureAlerts,
                       List<RecoveryEvent> recoveries,
                       List<OpenIncident> digestIncidents) {
        boolean digestDue() {
            return !digestIncidents.isEmpty();
        }
    }

    record RecoveryEvent(OpenIncident incident, PluginState currentState, Instant recoveredAt) {
    }

    static final class OpenIncident {
        private final String pluginId;
        private final Instant firstSeenAt;
        private Instant lastSeenAt;
        private PluginState currentState;
        private boolean failureAlertSent;

        private OpenIncident(String pluginId, Instant firstSeenAt, PluginState currentState) {
            this.pluginId = pluginId;
            this.firstSeenAt = firstSeenAt;
            this.lastSeenAt = firstSeenAt;
            this.currentState = currentState;
        }

        OpenIncident(String pluginId,
                     Instant firstSeenAt,
                     Instant lastSeenAt,
                     PluginState currentState,
                     boolean failureAlertSent) {
            this.pluginId = pluginId;
            this.firstSeenAt = firstSeenAt;
            this.lastSeenAt = lastSeenAt;
            this.currentState = currentState;
            this.failureAlertSent = failureAlertSent;
        }

        String pluginId() {
            return pluginId;
        }

        Instant firstSeenAt() {
            return firstSeenAt;
        }

        Instant lastSeenAt() {
            return lastSeenAt;
        }

        PluginState currentState() {
            return currentState;
        }

        boolean failureAlertSent() {
            return failureAlertSent;
        }

        void update(PluginState state, Instant observedAt) {
            this.currentState = state;
            this.lastSeenAt = observedAt;
        }

        void markFailureAlertSent() {
            this.failureAlertSent = true;
        }

        OpenIncident copy() {
            return new OpenIncident(pluginId, firstSeenAt, lastSeenAt, currentState, failureAlertSent);
        }
    }
}
