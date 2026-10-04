package com.everyarrow.dittoe.swarm.runner;

import com.everyarrow.dittoe.swarm.runner.activemq.queue.ActiveMQQueueManager;
import com.everyarrow.dittoe.swarm.runner.aws.AwsProvider;
import com.everyarrow.dittoe.swarm.runner.lifecycle.RunnerLifecycle;
import com.everyarrow.dittoe.swarm.runner.lifecycle.RunnerLifecycleFileJournal;
import com.everyarrow.dittoe.swarm.runner.lifecycle.RunnerHealthCheck;
import com.everyarrow.dittoe.swarm.runner.local.LocalProvider;
import com.everyarrow.dittoe.swarm.runner.manager.queue.QueueManager;
import com.everyarrow.dittoe.swarm.runner.retirement.RunnerRetirementPolicy;
import com.everyarrow.dittoe.swarm.runner.utils.ConfigUtils;
import com.everyarrow.dittoe.swarm.runner.utils.Utils;
import com.everyarrow.dittoe.swarm.runner.worker.WorkerScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class DittoeRunner {
    private static final String VALIDATE_RUNTIME_ARGUMENT = "--validate-runtime";
    private static final String HEALTHCHECK_ARGUMENT = "--healthcheck";
    private static final Logger logger = LoggerFactory.getLogger(DittoeRunner.class);
    private static final long QUEUE_RECONNECT_DELAY_MILLIS = 5_000;

    private static volatile QueueManager activeQueueManager;
    private static Provider activeProvider;
    private static RunnerLifecycle lifecycle;
    private static RunnerRetirementPolicy retirementPolicy;

    public static void main(String[] args) throws IOException {
        if (args.length == 2 && "--installation".equals(args[0])) {
            com.everyarrow.installation.InstallationCli.main(new String[]{args[1]});
            return;
        }

        ConfigUtils.load(!isHealthCheckRequested(args) && !isRuntimeValidationRequested(args));
        if (isHealthCheckRequested(args)) {
            System.exit(runHealthCheck());
            return;
        }
        Log4jConfig.initialize();
        requireWritableWorkingDirectory(Path.of(ConfigUtils.getConfig().getRunnerWorkingDirectory()));
        if (isRuntimeValidationRequested(args)) {
            logger.info("DITTOE Runner packaged runtime validation passed");
            return;
        }

        switch (ConfigUtils.getConfig().getProviderType()) {
            case EC2:
                activeProvider = new AwsProvider(ConfigUtils.getConfig().getAwsConfig());
                break;
            case DOCKER:
                activeProvider = new LocalProvider(ConfigUtils.getConfig().getRunnerId());
                break;
            default:
                throw new IllegalStateException(
                        "Provider " + ConfigUtils.getConfig().getProviderType() + " is not implemented");
        }
        retirementPolicy = RunnerRetirementPolicy.forProvider(
                ConfigUtils.getConfig().getProviderType(), Utils::shutDownInstance);

        RunnerLifecycleFileJournal lifecycleJournal = new RunnerLifecycleFileJournal(resolveLifecycleJournalPath(
                Path.of(ConfigUtils.getConfig().getRunnerWorkingDirectory()),
                System.getenv("HOSTNAME"),
                activeProvider.getInstanceId()));
        lifecycle = new RunnerLifecycle(
                Duration.ofSeconds(ConfigUtils.getConfig().getShutdownGraceSeconds()),
                Duration.ofSeconds(ConfigUtils.getConfig().getShutdownTerminationWaitSeconds()),
                lifecycleJournal,
                lifecycleJournal.readBlockedAttemptId());
        registerProcessShutdownHook();
        WorkerScheduler.get().scheduleWithFixedDelay(() -> {
            try {
                lifecycle.refreshHealth();
            } catch (RuntimeException failure) {
                logger.error("Runner health evidence could not be refreshed", failure);
            }
        }, 0, 10, TimeUnit.SECONDS);

        logger.info("DITTOE Runner starting");
        listenWithReconnect();
    }

    private static void listenWithReconnect() {
        while (!Thread.currentThread().isInterrupted() && !lifecycle.isDrainRequested()) {
            QueueManager queueManager = null;
            try {
                queueManager = new ActiveMQQueueManager(ConfigUtils.getConfig().getActiveMqConfig());
                activeQueueManager = queueManager;
                lifecycle.markConnected();
                queueManager.listen();
                if (!lifecycle.isDrainRequested()) {
                    lifecycle.markDisconnected();
                    logger.warn("Queue listener returned unexpectedly; reconnecting");
                }
            } catch (RuntimeException e) {
                if (!lifecycle.isDrainRequested()) {
                    lifecycle.markDisconnected();
                    logger.error("Queue connection failed; reconnecting in {} ms", QUEUE_RECONNECT_DELAY_MILLIS, e);
                }
            } finally {
                if (queueManager != null && !lifecycle.isDrainRequested()) {
                    queueManager.shutdown();
                }
            }

            if (lifecycle.isDrainRequested()) {
                break;
            }
            try {
                Thread.sleep(QUEUE_RECONNECT_DELAY_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public static QueueManager getActiveQueueManager() {
        return activeQueueManager;
    }

    static Path resolveLifecycleJournalPath(Path workingDirectory, String hostname, String instanceId) {
        String identity = hostname;
        if (identity == null || identity.isBlank()) {
            identity = instanceId;
        }
        if (identity == null || identity.isBlank()) {
            identity = "runner";
        }
        String safeIdentity = identity.replaceAll("[^A-Za-z0-9._-]", "_");
        return workingDirectory.resolve("dittoe-runner-lifecycle-" + safeIdentity + ".json");
    }

    public static Provider getActiveProvider() {
        return activeProvider;
    }

    public static RunnerLifecycle getLifecycle() {
        if (lifecycle == null) {
            throw new IllegalStateException("DittoeRunner lifecycle has not been initialized");
        }
        return lifecycle;
    }

    public static void markBrokerConnected() {
        getLifecycle().markConnected();
    }

    public static void markBrokerDisconnected() {
        getLifecycle().markDisconnected();
    }

    public static CompletableFuture<RunnerLifecycle.Snapshot> requestShutdown(String reason) {
        return getLifecycle().requestDrain(
                reason,
                DittoeRunner::stopAccepting,
                DittoeRunner::cleanupQueueManager,
                DittoeRunner::terminateRunner);
    }

    public static RunnerRetirementPolicy getRetirementPolicy() {
        if (retirementPolicy == null) {
            throw new IllegalStateException("DITTOE Runner retirement policy has not been initialized");
        }
        return retirementPolicy;
    }

    public static void handleDurableTerminalOutcome(
            String commandProvider,
            boolean shortLived,
            boolean cleanupConfirmed) {
        RunnerRetirementPolicy policy = getRetirementPolicy();
        policy.validateExecutionOwnership(commandProvider, shortLived);
        switch (policy.afterDurableOutcome(cleanupConfirmed)) {
            case RETURN_TO_CAPACITY -> logger.info("Reusable runner returned to capacity");
            case DRAIN_AND_RETIRE -> requestShutdown("owned short-lived pipeline reached a terminal state");
            case QUARANTINE -> quarantineAfterProcessCleanupFailure(
                    lifecycle == null ? "unknown" : lifecycle.snapshot().workId());
        }
    }

    public static void quarantineAfterProcessCleanupFailure(String attemptId) {
        logger.error("Quarantining runner after cleanup could not be confirmed for attempt {}", attemptId);
        getLifecycle().quarantine("Process cleanup could not be confirmed; operator review required");
        stopAccepting();
    }

    private static void stopAccepting() {
        QueueManager queueManager = activeQueueManager;
        if (queueManager != null) {
            queueManager.stopAccepting();
        }
    }

    private static void cleanupQueueManager() {
        QueueManager queueManager = activeQueueManager;
        if (queueManager != null) {
            queueManager.shutdown();
            activeQueueManager = null;
        }
        WorkerScheduler.shutdown(Duration.ofSeconds(
                ConfigUtils.getConfig().getShutdownTerminationWaitSeconds()));
    }

    private static void terminateRunner() throws IOException, InterruptedException {
        try {
            getRetirementPolicy().completeDrain();
        } catch (IOException | InterruptedException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Runner retirement failed", e);
        }
    }

    private static void registerProcessShutdownHook() {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                RunnerLifecycle.Snapshot snapshot = lifecycle.requestDrain(
                                "JVM shutdown",
                                DittoeRunner::stopAccepting,
                                DittoeRunner::cleanupQueueManager,
                                () -> {
                                })
                        .get(
                                ConfigUtils.getConfig().getDeploymentShutdownAllowanceSeconds(),
                                TimeUnit.SECONDS);
                logger.info("JVM shutdown drain completed with state={}", snapshot.state());
            } catch (Exception e) {
                logger.error("JVM shutdown drain did not complete cleanly", e);
            }
        }, "dittoe-runner-jvm-shutdown"));
    }

    static Path requireWritableWorkingDirectory(Path workingDirectory) {
        Path resolved = workingDirectory.toAbsolutePath().normalize();
        if (!Files.isDirectory(resolved) || !Files.isWritable(resolved)) {
            throw new IllegalStateException(
                    "DITTOE Runner working directory was not initialized as writable: " + resolved);
        }
        return resolved;
    }

    static boolean isRuntimeValidationRequested(String[] args) {
        return args != null && args.length == 1 && VALIDATE_RUNTIME_ARGUMENT.equals(args[0]);
    }

    static boolean isHealthCheckRequested(String[] args) {
        return args != null && args.length == 1 && HEALTHCHECK_ARGUMENT.equals(args[0]);
    }

    private static int runHealthCheck() {
        Path workingDirectory = Path.of(ConfigUtils.getConfig().getRunnerWorkingDirectory());
        Path journal = resolveLifecycleJournalPath(
                workingDirectory, System.getenv("HOSTNAME"), ConfigUtils.getConfig().getRunnerId());
        RunnerHealthCheck.Result result = RunnerHealthCheck.inspect(journal);
        System.out.printf("%s: %s%n", result.state(), result.detail());
        return result.healthy() ? 0 : 1;
    }
}
