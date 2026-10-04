package com.everyarrow.eventengine.plugins.healthmonitor;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthIncidentTracker.OpenIncident;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthIncidentTracker.PollOutcome;
import com.everyarrow.eventengine.plugins.healthmonitor.PluginHealthIncidentTracker.RecoveryEvent;
import com.everyarrow.eventengine.spi.plugin.BackgroundPlugin;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

public class PluginHealthMonitorPlugin implements BackgroundPlugin {

    static final String PLUGIN_ID = "plugin-health-monitor";
    static final String SLACK_WEBHOOK_URL_CONFIG = "PLUGIN_HEALTH_MONITOR_SLACK_WEBHOOK_URL";
    static final String POLL_INTERVAL_SECONDS_CONFIG = "PLUGIN_HEALTH_MONITOR_POLL_INTERVAL_SECONDS";
    static final String DIGEST_INTERVAL_SECONDS_CONFIG = "PLUGIN_HEALTH_MONITOR_DIGEST_INTERVAL_SECONDS";
    static final String STARTUP_GRACE_SECONDS_CONFIG = "PLUGIN_HEALTH_MONITOR_STARTUP_GRACE_SECONDS";
    static final String ENV_LABEL_CONFIG = "PLUGIN_HEALTH_MONITOR_ENV_LABEL";
    static final String HOST_LABEL_CONFIG = "PLUGIN_HEALTH_MONITOR_HOST_LABEL";

    private static final Logger logger = LoggerFactory.getLogger(PluginHealthMonitorPlugin.class);
    private static final long DEFAULT_POLL_INTERVAL_SECONDS = 60L;
    private static final long DEFAULT_DIGEST_INTERVAL_SECONDS = 1800L;
    private static final long DEFAULT_STARTUP_GRACE_SECONDS = 60L;

    private final Clock clock;
    private final PluginHealthSlackFormatter formatter = new PluginHealthSlackFormatter();

    private volatile ScheduledExecutorService scheduler;
    private volatile Engine engine;
    private volatile PluginHealthSlackNotifier notifier;
    private volatile PluginHealthIncidentTracker incidentTracker;
    private volatile boolean started;
    private volatile String environmentLabel = "unknown";
    private volatile String hostLabel = "unknown";

    public PluginHealthMonitorPlugin() {
        this(Clock.systemUTC());
    }

    PluginHealthMonitorPlugin(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public void onStart(EnginePluginContext ctx) {
        engine = requireEngine(ctx);
        String webhookUrl = trimToNull(ctx.get(SLACK_WEBHOOK_URL_CONFIG));
        long pollIntervalSeconds = positiveLong(ctx.get(POLL_INTERVAL_SECONDS_CONFIG), DEFAULT_POLL_INTERVAL_SECONDS);
        long digestIntervalSeconds = positiveLong(ctx.get(DIGEST_INTERVAL_SECONDS_CONFIG), DEFAULT_DIGEST_INTERVAL_SECONDS);
        long startupGraceSeconds = positiveLong(ctx.get(STARTUP_GRACE_SECONDS_CONFIG), DEFAULT_STARTUP_GRACE_SECONDS);

        environmentLabel = firstNonBlank(
                ctx.get(ENV_LABEL_CONFIG),
                ctx.get("EA_RUNTIME_ENV"),
                ctx.get("EA_ENVIRONMENT"),
                "unknown");
        hostLabel = firstNonBlank(
                ctx.get(HOST_LABEL_CONFIG),
                ctx.get("HOSTNAME"),
                ctx.get("COMPUTERNAME"),
                "unknown");

        if (webhookUrl == null) {
            notifier = null;
            incidentTracker = null;
            scheduler = null;
            started = true;
            logger.info("[plugin-health-monitor] started with notifications disabled because {} is not configured env={} host={}",
                    SLACK_WEBHOOK_URL_CONFIG,
                    environmentLabel,
                    hostLabel);
            return;
        }

        notifier = createNotifier(webhookUrl);
        incidentTracker = new PluginHealthIncidentTracker(Duration.ofSeconds(digestIntervalSeconds));
        scheduler = Executors.newSingleThreadScheduledExecutor(threadFactory());
        started = true;

        scheduler.scheduleWithFixedDelay(
                this::pollSafely,
                startupGraceSeconds,
                pollIntervalSeconds,
                TimeUnit.SECONDS);

        logger.info("[plugin-health-monitor] started with pollInterval={}s digestInterval={}s startupGrace={}s env={} host={}",
                pollIntervalSeconds,
                digestIntervalSeconds,
                startupGraceSeconds,
                environmentLabel,
                hostLabel);
    }

    @Override
    public void onStop() {
        started = false;
        ScheduledExecutorService executor = scheduler;
        scheduler = null;
        if (executor != null) {
            executor.shutdownNow();
        }
        logger.info("[plugin-health-monitor] stopped");
    }

    @Override
    public PluginHealthResult health(EnginePluginContext ctx) {
        PluginHealthResult.Builder builder = PluginHealthResult.builder(PLUGIN_ID);

        Engine resolvedEngine = ctx == null ? null : ctx.getService(Engine.class);
        if (resolvedEngine == null) {
            builder.down("engine", "Plugin health monitor requires Engine in plugin context");
            return builder.build();
        }
        builder.up("engine", "Engine is available");

        String webhookUrl = ctx == null ? null : ctx.get(SLACK_WEBHOOK_URL_CONFIG);
        if (trimToNull(webhookUrl) == null) {
            builder.up("notifications",
                    SLACK_WEBHOOK_URL_CONFIG + " is not configured; Slack notifications are disabled");
            return builder.build();
        }
        builder.up("config:" + SLACK_WEBHOOK_URL_CONFIG, "Slack webhook URL configured");

        if (!started) {
            builder.warn("scheduler", "Scheduler has not started yet");
            return builder.build();
        }

        ScheduledExecutorService executor = scheduler;
        if (executor == null || executor.isShutdown()) {
            builder.down("scheduler", "Scheduler is unavailable after startup");
            return builder.build();
        }
        builder.up("scheduler", "Scheduler is running");
        return builder.build();
    }

    void runPoll() {
        if (engine == null || notifier == null || incidentTracker == null) {
            logger.warn("[plugin-health-monitor] skipping poll because startup is incomplete");
            return;
        }

        Instant observedAt = clock.instant();
        JsonObject readiness = engine.getPluginManager().readinessJson();
        PluginHealthSnapshot snapshot = PluginHealthSnapshot.from(readiness, observedAt);
        logger.info("[plugin-health-monitor] polled readiness: plugins={} down={} quarantined={}",
                snapshot.plugins().size(),
                snapshot.downCount(),
                snapshot.quarantinedCount());

        PollOutcome outcome = incidentTracker.observe(snapshot, observedAt);
        for (OpenIncident incident : outcome.pendingFailureAlerts()) {
            sendFailureAlert(incident, observedAt);
        }
        for (RecoveryEvent recovery : outcome.recoveries()) {
            sendRecoveryAlert(recovery, observedAt);
        }
        if (outcome.digestDue()) {
            sendDigest(outcome.digestIncidents(), observedAt);
        } else {
            logger.info("[plugin-health-monitor] no digest due");
        }
    }

    PluginHealthSlackNotifier createNotifier(String webhookUrl) {
        return new PluginHealthSlackNotifier.WebhookNotifier(webhookUrl);
    }

    private void pollSafely() {
        try {
            runPoll();
        } catch (Exception ex) {
            logger.error("[plugin-health-monitor] poll failed: {}", ex.getMessage(), ex);
        }
    }

    private void sendFailureAlert(OpenIncident incident, Instant observedAt) {
        String message = formatter.formatFailure(incident, environmentLabel, hostLabel, observedAt);
        try {
            notifier.send(message);
            incidentTracker.markFailureAlertSent(incident.pluginId());
            logger.warn("[plugin-health-monitor] failure alert sent for {}", incident.pluginId());
        } catch (Exception ex) {
            logger.error("[plugin-health-monitor] failure alert send failed for {}: {}",
                    incident.pluginId(),
                    ex.getMessage(),
                    ex);
        }
    }

    private void sendRecoveryAlert(RecoveryEvent recovery, Instant observedAt) {
        String message = formatter.formatRecovery(recovery, environmentLabel, hostLabel, observedAt);
        try {
            notifier.send(message);
            logger.info("[plugin-health-monitor] recovery alert sent for {}", recovery.incident().pluginId());
        } catch (Exception ex) {
            logger.error("[plugin-health-monitor] recovery alert send failed for {}: {}",
                    recovery.incident().pluginId(),
                    ex.getMessage(),
                    ex);
        }
    }

    private void sendDigest(java.util.List<OpenIncident> incidents, Instant observedAt) {
        String message = formatter.formatDigest(incidents, environmentLabel, hostLabel, observedAt);
        try {
            notifier.send(message);
            incidentTracker.markDigestSent(observedAt);
            logger.warn("[plugin-health-monitor] digest sent for {} open incident(s)", incidents.size());
        } catch (Exception ex) {
            logger.error("[plugin-health-monitor] digest send failed: {}", ex.getMessage(), ex);
        }
    }

    private Engine requireEngine(EnginePluginContext ctx) {
        Engine resolvedEngine = ctx == null ? null : ctx.getService(Engine.class);
        if (resolvedEngine == null) {
            throw new IllegalStateException("Engine is required in EnginePluginContext");
        }
        return resolvedEngine;
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private long positiveLong(String value, long fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            long parsed = Long.parseLong(value.trim());
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "unknown";
    }

    private ThreadFactory threadFactory() {
        return runnable -> {
            Thread thread = new Thread(runnable, "plugin-health-monitor");
            thread.setDaemon(true);
            return thread;
        };
    }
}
