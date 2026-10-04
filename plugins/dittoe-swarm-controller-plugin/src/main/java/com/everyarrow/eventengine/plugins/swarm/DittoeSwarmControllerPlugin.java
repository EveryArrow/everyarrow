package com.everyarrow.eventengine.plugins.swarm;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.plugins.swarm.processors.SwarmCommandProcessor;
import com.everyarrow.eventengine.plugins.swarm.processors.SwarmProvisioningProcessor;
import com.everyarrow.eventengine.plugins.swarm.processors.SwarmScheduleProcessor;
import com.everyarrow.eventengine.plugins.swarm.domain.SwarmProvisioningWorkflow;
import com.everyarrow.eventengine.spi.plugin.BackgroundPlugin;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.queues.QueueProducer;
import com.everyarrow.utilities.queues.artemis.ArtemisQueueClient;
import com.everyarrow.utilities.queues.artemis.ArtemisQueueConfig;
import com.everyarrow.utilities.queues.artemis.ArtemisQueueProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * BackgroundPlugin that bootstraps the dittoe-swarm controller within the
 * event-engine process.
 *
 * <p>All business logic - queue consumption, scheduling, and EC2 provisioning -
 * is handled by annotation-driven {@code ServiceCallHandler} classes that the
 * engine discovers automatically:
 * <ul>
 *   <li>{@link SwarmCommandProcessor} - queue consumer ({@code @ArtemisQueueSubscription})</li>
 *   <li>{@link SwarmScheduleProcessor} - cron schedule evaluator ({@code @CalendarJob})</li>
 *   <li>{@link SwarmProvisioningProcessor} - EC2 runner instance launcher</li>
 * </ul>
 *
 * <p>This plugin's {@code onStart} is limited to registering a shared
 * {@link QueueProducer} in the cross-plugin service locator so other plugins can
 * send messages to Artemis queues without coupling to the controller.
 *
 * <h2>Environment variables</h2>
 * <ul>
 *   <li>{@code JMS_BROKER_URL} - Artemis broker URL</li>
 *   <li>{@code JMS_USERNAME} - Artemis credentials</li>
 *   <li>{@code JMS_PASSWORD} - Artemis credentials</li>
 * </ul>
 */
public class DittoeSwarmControllerPlugin implements BackgroundPlugin {

    private static final Logger logger = LoggerFactory.getLogger(DittoeSwarmControllerPlugin.class);
    private static final String PLUGIN_ID = "dittoe-swarm-controller";
    private static final String HEALTH_SERVICE_TYPE = "get_supported_servers_with_properties";

    private ArtemisQueueClient producerClient;
    private ScheduledExecutorService executionWatchdog;

    @Override
    public void onStart(EnginePluginContext ctx) throws Exception {
        logger.info("[swarm-controller] Starting up");

        Environment env = Environment.getInstance();
        String brokerUrl = env.get("JMS_BROKER_URL");
        String username = env.get("JMS_USERNAME");
        String password = env.get("JMS_PASSWORD");

        if (brokerUrl != null) {
            producerClient = new ArtemisQueueClient(
                    new ArtemisQueueConfig(brokerUrl, username, password, 0));
            ctx.registerService(QueueProducer.class, new ArtemisQueueProducer(producerClient));
            logger.info("[swarm-controller] QueueProducer registered in EnginePluginContext");
        } else {
            logger.warn("[swarm-controller] JMS_BROKER_URL not set - QueueProducer not registered");
        }

        long provisioningTimeoutSeconds = Long.parseLong(
                env.get("SWARM_PROVISIONING_TIMEOUT_SECONDS", "600"));
        long heartbeatTimeoutSeconds = Long.parseLong(
                env.get("SWARM_HEARTBEAT_TIMEOUT_SECONDS", "180"));
        executionWatchdog = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "swarm-execution-watchdog");
            thread.setDaemon(true);
            return thread;
        });
        executionWatchdog.scheduleWithFixedDelay(() -> {
            int reconciled = SwarmProvisioningWorkflow.reconcileStaleExecutions(
                    Duration.ofSeconds(provisioningTimeoutSeconds),
                    Duration.ofSeconds(heartbeatTimeoutSeconds));
            if (reconciled > 0) {
                logger.warn("[swarm-watchdog] Reconciled {} stale executions to TIMED_OUT", reconciled);
            }
        }, 60, 60, TimeUnit.SECONDS);

        logger.info("[swarm-controller] Startup complete - handlers are annotation-driven");
    }

    @Override
    public void onStop() {
        logger.info("[swarm-controller] Shutting down");

        if (executionWatchdog != null) {
            executionWatchdog.shutdownNow();
        }

        if (producerClient != null) {
            try {
                producerClient.close();
            } catch (Exception e) {
                logger.error("[swarm-controller] Error closing producer client", e);
            }
        }

        logger.info("[swarm-controller] Shutdown complete");
    }

    @Override
    public PluginHealthResult health(EnginePluginContext ctx) {
        PluginHealthResult.Builder builder = PluginHealthResult.builder(PLUGIN_ID);
        Engine engine = ctx == null ? null : ctx.getService(Engine.class);
        if (engine == null) {
            builder.down("engine", "Swarm controller requires Engine in plugin context");
            return builder.build();
        }

        builder.up("engine", "Engine is available");
        verifyReadOnlyBackendCall(engine, builder);
        return builder.build();
    }

    private void verifyReadOnlyBackendCall(Engine engine, PluginHealthResult.Builder builder) {
        try {
            verifySupportedServersReadable();
            builder.up("backend:" + HEALTH_SERVICE_TYPE, "Read-only TAP backend call succeeded as Event Manager service worker");
        } catch (Exception e) {
            builder.down("backend:" + HEALTH_SERVICE_TYPE, e.getMessage());
        }
    }

    private void verifySupportedServersReadable() throws Exception {
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("select 1 from connector.supported_servers limit 1");
             ResultSet ignored = ps.executeQuery()) {
            // A fresh installation may legitimately have no configured servers.
            // Executing the query successfully is the backend-readiness proof.
        }
    }
}
