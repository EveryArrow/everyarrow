package com.everyarrow.dittoe.swarm.runner.handler;

import com.everyarrow.dittoe.swarm.runner.Log4jConfig;
import com.everyarrow.dittoe.swarm.runner.DittoeRunner;
import com.everyarrow.dittoe.swarm.runner.config.Config;
import com.everyarrow.dittoe.swarm.runner.config.DatabaseConfig;
import com.everyarrow.dittoe.swarm.runner.instrumentation.Instrumentation;
import com.everyarrow.dittoe.swarm.runner.instrumentation.Pipeline;
import com.everyarrow.dittoe.swarm.runner.instrumentation.Task;
import com.everyarrow.dittoe.swarm.runner.lifecycle.RunnerLifecycle;
import com.everyarrow.dittoe.swarm.runner.manager.queue.CompletionReportException;
import com.everyarrow.dittoe.swarm.runner.utils.ConfigUtils;
import com.everyarrow.dittoe.swarm.runner.worker.HeartbeatWorker;
import com.everyarrow.dittoe.swarm.runner.worker.WorkerScheduler;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sun.management.OperatingSystemMXBean;

import org.apache.logging.log4j.ThreadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Handler for processing incoming SQS messages that instruct starting
 * pipelines.
 * <p>
 * This class validates the message for the local instance, downloads required
 * files,
 * sets up instrumentation, and runs the pipeline in a separate thread.
 * It concurrently streams standard output logs and captures error output
 * separately.
 */
public class RunPipelineHandler {
    private static final Logger logger = LoggerFactory.getLogger(RunPipelineHandler.class);
    private static final String ENGINE_INSTRUMENTATION_PREFIX = "EA_INSTRUMENTATION:";

    /**
     * Processes the incoming SQS message to start a pipeline if it pertains to the
     * current EC2 instance.
     *
     * @param body The JSON object containing details about the pipeline to be
     *             executed.
     * @return true if the pipeline starts successfully, false otherwise.
     */
    public static boolean handle(JsonObject body) {
        logger.debug("handle() invoked for runner pipeline command");

        if (!hasRequiredExecutionContract(body)) {
            logger.warn("Pipeline execution message is missing required execution identity");
            return false;
        }
        if (!isMessageForLocalInstance(body)) {
            String targetId = body.get("instanceId").getAsString();
            logger.debug("Message instanceId={} does not match local instance; ignoring", targetId);
            return false;
        }
        try {
            DittoeRunner.getRetirementPolicy().validateExecutionOwnership(
                    body.get("instanceProvider").getAsString(),
                    body.get("shortLived").getAsBoolean());
        } catch (IllegalArgumentException e) {
            logger.warn("Rejecting pipeline command with invalid runner ownership: {}", e.getMessage());
            return false;
        }

        try { com.everyarrow.installation.InstallationAuthorization.fromEnvironment().require("dittoe"); }
        catch (com.everyarrow.installation.AuthorizationException denied) {
            logger.warn("Machine authorization denied new pipeline work: {}", denied.reason());
            return false;
        }

        String claimedMetadataId = body.get("pipelineMetadataId").getAsString();
        String attemptId = body.get("pipelineExecutionId").getAsString();
        RunnerLifecycle.ClaimResult claim;
        // A local claim only reserves this JVM. The database arbitrates all pool
        // consumers and rejects old attempts before any child or target IO starts.
        try {
            Instrumentation admission = buildInstrumentation(body);
            if (!attemptId.equals(getPipelineExecutionId(claimedMetadataId, admission))
                    || !body.get("groupExecutionId").getAsString().equals(admission.getGroupExecutionId())) {
                throw new IllegalArgumentException("Command and instrumentation attempt identities differ");
            }
            claim = DittoeRunner.getLifecycle().claimForExecution(attemptId,
                    () -> admission.claimRunnerAttempt(claimedMetadataId, attemptId,
                            DittoeRunner.getActiveProvider().getInstanceId(), body.get("instanceProvider").getAsString()));
        } catch (Exception admissionFailure) {
            // A lost response may already have consumed the claim. Do not execute
            // or publish a guessed terminal result; the watchdog owns reconciliation.
            logger.error("Attempt admission unavailable; no child launched for {}", attemptId);
            return true;
        }
        if (claim == RunnerLifecycle.ClaimResult.DUPLICATE) { return true; }
        if (claim != RunnerLifecycle.ClaimResult.ACCEPTED) { return false; }
        logger.info("Canonical attempt admitted; spawning execution thread");
        Thread executionThread = new Thread(() -> {
            ScheduledFuture<?> heartbeat = null;
            String groupId = null;
            String metadataId = claimedMetadataId;
            boolean shortLived = false;
            boolean terminalSuccessful = false;
            boolean terminalOutcomeDurable = false;
            boolean processCleanupConfirmed = true;
            Instrumentation instrumentation = null;
            try {
                DittoeRunner.getLifecycle().markRunning(attemptId);
                groupId = body.get("pipelineMetadataGroupId").getAsString();
                shortLived = body.get("shortLived").getAsBoolean();
                String efsPipelinesDirectory = body.get("baseDir").getAsString();
                String pipelineRuntimeKey = safeRuntimeKey(metadataId);
                String startTime = body.get("startTime").getAsString();
                String orchestrationId = body.has("orchestrationId") ? body.get("orchestrationId").getAsString() : "";
                String customerId = body.has("customerId") ? body.get("customerId").getAsString() : "";
                String localId = DittoeRunner.getActiveProvider().getInstanceId();

                pruneOwnedArtifacts(metadataId);

                logger.debug("Building instrumentation context");
                instrumentation = buildInstrumentation(body);
                String pipelineExecId = getPipelineExecutionId(metadataId, instrumentation);

                // Set log directory and ThreadContext for this pipeline execution
                setLogDirectory(efsPipelinesDirectory, pipelineRuntimeKey, startTime,
                        metadataId, pipelineExecId, instrumentation.getGroupExecutionId(),
                        orchestrationId, customerId);

                logger.debug("Starting heartbeat scheduler for group={} metadata={} on instance={}", groupId,
                        metadataId, localId);
                heartbeat = scheduleHeartbeat(groupId, metadataId,
                        body.get("groupExecutionId").getAsString(), attemptId, localId);

                instrumentation.endTask(metadataId, Instrumentation.PIPELINE_QUEUED_TASK);

                prepareEngineInstrumentationMetadata(efsPipelinesDirectory, pipelineRuntimeKey, startTime);

                logger.info("Launching pipeline process for metadataId={}", metadataId);
                ExecutionResult result = executePipelineProcess(metadataId, attemptId, instrumentation, pipelineRuntimeKey,
                        efsPipelinesDirectory, startTime);
                processCleanupConfirmed = result.cleanupConfirmed();

                // Check for CSV file with errors before determining final status
                String csvFilePath = Path.of(ConfigUtils.getConfig().getRunnerWorkingDirectory(), metadataId + ".csv")
                        .toString();
                File csvFile = new File(csvFilePath);
                boolean hasErrorCsv = csvFile.exists() && csvFile.length() > 0;
                ExecutionSummary summary = loadExecutionSummary(efsPipelinesDirectory, pipelineRuntimeKey, startTime);
                if (summary != null) {
                    logger.info(
                            "Execution summary for {} -> rowsRead={}, rowsWritten={}, errorRows={}",
                            metadataId, summary.rowsRead(), summary.rowsWritten(), summary.errorRows());
                    try {
                        instrumentation.publishExecutionSummary(metadataId, summary.statistics());
                    } catch (IOException e) {
                        logger.warn("Could not publish EFS execution summary for metadataId={}: {}",
                                metadataId, e.getMessage());
                    }
                }

                if (DittoeRunner.getLifecycle().wasTimedOut(attemptId)) {
                    String message = DittoeRunner.getLifecycle().snapshot().error();
                    if (!processCleanupConfirmed) {
                        message = message + "; owned process cleanup could not be confirmed";
                    }
                    logger.warn("Pipeline {} timed out: {}", metadataId, message);
                    DittoeRunner.getActiveQueueManager().sendPipelineCompletedMessage(
                            groupId, metadataId, instrumentation, shortLived, "TIMED_OUT", message, processCleanupConfirmed);
                } else if (result.exitCode == 0) {
                    if (shouldFailBecauseAllRowsErrored(summary)) {
                        String message = buildAllRowsErroredMessage(summary);
                        logger.warn("Pipeline {} completed process successfully but all rows errored: {}", metadataId, message);
                        DittoeRunner.getActiveQueueManager().sendPipelineCompletedMessage(
                                groupId, metadataId, instrumentation, shortLived, "FAILED", message, processCleanupConfirmed);
                    } else if (hasErrorCsv || hasRowErrors(summary)) {
                        String message = buildCompletedWithErrorsMessage(hasErrorCsv, summary);
                        logger.info("Pipeline {} completed with errors: {}", metadataId, message);
                        DittoeRunner.getActiveQueueManager().sendPipelineCompletedMessage(
                                groupId, metadataId, instrumentation, shortLived, "COMPLETED_WITH_ERRORS", message, processCleanupConfirmed);
                        terminalSuccessful = true;
                    } else {
                        logger.info("Pipeline {} completed successfully", metadataId);
                        DittoeRunner.getActiveQueueManager().sendPipelineCompletedMessage(
                                groupId, metadataId, instrumentation, shortLived, "SUCCESSFUL", null, processCleanupConfirmed);
                        terminalSuccessful = true;
                    }
                } else {
                    logger.warn("Pipeline {} failed (exit code={})", metadataId, result.exitCode);
                    logger.error("Pipeline error output: {}", result.errorMessage);
                    DittoeRunner.getActiveQueueManager().sendPipelineCompletedMessage(
                            groupId, metadataId, instrumentation, shortLived, "FAILED", result.errorMessage, processCleanupConfirmed);
                }
                terminalOutcomeDurable = true;

            } catch (CompletionReportException e) {
                logger.error("Terminal result is retained for broker reconnect: {}", e.getMessage());
            } catch (InterruptedException e) {
                logger.error("Pipeline execution thread interrupted", e);
                reportUnexpectedFailure(groupId, metadataId, instrumentation, shortLived, e);
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                logger.error("Exception during pipeline execution", e);
                reportUnexpectedFailure(groupId, metadataId, instrumentation, shortLived, e);
            } finally {
                if (heartbeat != null) {
                    heartbeat.cancel(false);
                }
                // Clear ThreadContext to prevent memory leaks
                ThreadContext.clearAll();
                if (processCleanupConfirmed) {
                    DittoeRunner.getLifecycle().completeWork(attemptId, terminalSuccessful);
                } else if (!terminalOutcomeDurable) {
                    DittoeRunner.quarantineAfterProcessCleanupFailure(attemptId);
                }
                logger.debug("Execution thread finished with lifecycle outcome={}",
                        DittoeRunner.getLifecycle().snapshot().lastWorkState());
                if (terminalOutcomeDurable) {
                    DittoeRunner.handleDurableTerminalOutcome(
                            body.get("instanceProvider").getAsString(), shortLived, processCleanupConfirmed);
                }
            }
        }, "PipelineStarter-" + UUID.randomUUID());

        try {
            executionThread.start();
        } catch (RuntimeException e) {
            DittoeRunner.getLifecycle().completeWork(attemptId, false);
            logger.error("Could not start pipeline execution thread for {}", claimedMetadataId, e);
            return false;
        }

        return true;
    }

    private static boolean hasRequiredExecutionContract(JsonObject body) {
        return body != null
                && hasText(body, "instanceId")
                && hasText(body, "pipelineMetadataId")
                && hasText(body, "pipelineMetadataGroupId")
                && hasText(body, "groupExecutionId")
                && hasText(body, "pipelineExecutionId")
                && hasText(body, "instanceProvider")
                && hasText(body, "projectId")
                && hasText(body, "baseDir")
                && hasText(body, "pipelineName")
                && hasText(body, "startTime")
                && body.has("shortLived")
                && body.get("shortLived").isJsonPrimitive()
                && body.has("instrumentation")
                && body.get("instrumentation").isJsonObject();
    }

    private static boolean hasText(JsonObject body, String name) {
        if (!body.has(name) || body.get(name).isJsonNull() || !body.get(name).isJsonPrimitive()) {
            return false;
        }
        try {
            return !body.get(name).getAsString().isBlank();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void reportUnexpectedFailure(String groupId, String metadataId,
            Instrumentation instrumentation, boolean shortLived, Exception failure) {
        if (groupId == null || metadataId == null || instrumentation == null) {
            logger.error("Cannot report terminal runner failure because execution context is incomplete");
            return;
        }

        String message = failure.getMessage() == null
                ? failure.getClass().getSimpleName()
                : failure.getClass().getSimpleName() + ": " + failure.getMessage();
        try {
            DittoeRunner.getActiveQueueManager().sendPipelineCompletedMessage(
                    groupId, metadataId, instrumentation, shortLived, "FAILED", message);
        } catch (RuntimeException reportingFailure) {
            logger.error("Could not report terminal runner failure for metadataId={}", metadataId, reportingFailure);
        }
    }

    /**
     * Sets the log directory for the pipeline execution and configures
     * ThreadContext (MDC)
     * for SocketAppender metadata.
     *
     * @param efsPipelinesDirectory The base directory for logs
     * @param pipelineRuntimeKey    The stable filesystem key for the pipeline
     * @param pipelineStartTime     The start time of the pipeline execution
     * @param pipelineMetadataId    The pipeline metadata ID
     * @param pipelineExecutionId   The pipeline execution ID
     * @param groupExecutionId      The group execution ID
     * @param orchestrationId       The orchestration ID
     * @param customerId            The customer ID
     * @throws IOException If there's an error creating directories
     */
    private static void setLogDirectory(String efsPipelinesDirectory, String pipelineRuntimeKey, String pipelineStartTime,
            String pipelineMetadataId, String pipelineExecutionId, String groupExecutionId,
            String orchestrationId, String customerId) throws IOException {
        // Set the log directory to
        // {efsPipelinesDirectory}/{pipelineMetadataId}/{startTime}/{pipelineExecutionId}
        // This ensures uniqueness preventing race conditions or overwrites.
        String logDir = Paths.get(efsPipelinesDirectory, pipelineRuntimeKey, pipelineStartTime, pipelineExecutionId)
                .toString();

        // Create the log directory if it doesn't exist
        Files.createDirectories(Paths.get(logDir));

        ThreadContext.put("pipelineMetadataId", pipelineMetadataId);
        ThreadContext.put("pipelineExecutionId", pipelineExecutionId);
        ThreadContext.put("groupExecutionId", groupExecutionId);
        ThreadContext.put("orchestrationId", orchestrationId);
        ThreadContext.put("customerId", customerId);
        // Important: this key is used by RoutingAppender to determine the file path
        ThreadContext.put("logDirectory", logDir);

        // Ensure Log4j is initialized (only runs once globally)
        Log4jConfig.initialize();

        logger.info("Configured pipeline context: dir={} metadataId={} execId={}",
                logDir, pipelineMetadataId, pipelineExecutionId);
    }

    /**
     * Validates that the incoming message is intended for this instance.
     */
    private static boolean isMessageForLocalInstance(JsonObject body) {
        logger.debug("isMessageForLocalInstance() checking payload");
        String received = body.get("instanceId").getAsString();
        String local = DittoeRunner.getActiveProvider().getInstanceId();
        logger.debug("Comparing receivedId={} to localId={}", received, local);
        return received.equals(local);
    }

    /**
     * Schedules periodic heartbeat messages to maintain the pipeline execution
     * session.
     */
    private static ScheduledFuture<?> scheduleHeartbeat(String pipelineMetadataGroupId, String pipelineMetadataId,
            String groupExecutionId, String pipelineExecutionId, String instanceId) {
        logger.debug("scheduleHeartbeat() every 2 minutes for group={} pipeline={} on instance={}",
                pipelineMetadataGroupId, pipelineMetadataId, instanceId);
        return WorkerScheduler.get().scheduleAtFixedRate(
                new HeartbeatWorker(pipelineMetadataGroupId, pipelineMetadataId,
                        groupExecutionId, pipelineExecutionId, instanceId),
                0, 2, TimeUnit.MINUTES);
    }

    /**
     * Executes the pipeline process by running the Java process, capturing errors,
     * and tailing the runner log file until the process terminates.
     */
    private static ExecutionResult executePipelineProcess(
            String pipelineMetadataId,
            String attemptId,
            Instrumentation instrumentation,
            String pipelineRuntimeKey,
            String efsPipelinesDirectory,
            String startTime) throws IOException, InterruptedException {
        logger.debug("executePipelineProcess() for metadataId={}", pipelineMetadataId);
        Process process = runPipelineJavaProcess(pipelineMetadataId, pipelineRuntimeKey,
                efsPipelinesDirectory, startTime);
        Config config = ConfigUtils.getConfig();
        PipelineProcessSupervisor supervisor = new PipelineProcessSupervisor(
                Duration.ofSeconds(config.getPipelineExecutionDeadlineSeconds()),
                Duration.ofSeconds(config.getShutdownTerminationWaitSeconds()),
                Duration.ofSeconds(config.getProcessForcedTerminationWaitSeconds()),
                Duration.ofSeconds(config.getProcessStreamJoinWaitSeconds()));
        DittoeRunner.getLifecycle().registerTermination(
                attemptId,
                () -> supervisor.terminateOwnedTree(pipelineMetadataId, process));

        String groupExecId = instrumentation.getGroupExecutionId();
        String pipelineExecId = getPipelineExecutionId(pipelineMetadataId, instrumentation);
        Map<String, String> logContext = ThreadContext.getImmutableContext();

        // Capture and stream stdout from child process through Log4j (goes to EFS +
        // SocketAppender)
        Thread stdoutThread = new Thread(
            () -> captureAndLogStream(process.getInputStream(), pipelineMetadataId, instrumentation, logContext),
                "StdoutCapturer-" + pipelineMetadataId);
        logger.debug("Starting stdout capture thread");
        stdoutThread.setDaemon(true);
        stdoutThread.start();

        // Capture stderr for error reporting
        BoundedDiagnosticTail errorOutput = new BoundedDiagnosticTail(config.getDiagnosticTailCharacters());
        Thread errorThread = new Thread(
            () -> captureErrorStream(process, pipelineMetadataId, logContext, errorOutput),
                "ErrorCapturer-" + pipelineMetadataId);
        logger.debug("Starting error capture thread");
        errorThread.setDaemon(true);
        errorThread.start();

        boolean completedBeforeDeadline = false;
        boolean interrupted = false;
        try {
            completedBeforeDeadline = supervisor.awaitExecution(process);
        } catch (InterruptedException e) {
            interrupted = true;
            DittoeRunner.getLifecycle().timeoutWork(
                    attemptId,
                    "Pipeline execution thread was interrupted for work " + attemptId);
        }
        if (!completedBeforeDeadline && !DittoeRunner.getLifecycle().wasTimedOut(attemptId)) {
            DittoeRunner.getLifecycle().timeoutWork(
                    attemptId,
                    "Pipeline execution deadline of " + config.getPipelineExecutionDeadlineSeconds()
                            + " seconds expired for work " + attemptId);
        }
        if (DittoeRunner.getLifecycle().wasTimedOut(attemptId)) {
            try {
                supervisor.terminateOwnedTree(pipelineMetadataId, process);
            } catch (InterruptedException e) {
                interrupted = true;
            } catch (IllegalStateException e) {
                logger.error("Could not confirm owned process cleanup for pipeline {}: {}",
                        pipelineMetadataId, e.getMessage());
            }
        } else {
            supervisor.confirmNormalExit();
        }
        boolean readersStopped;
        try {
            readersStopped = supervisor.joinReaders(process, stdoutThread, errorThread);
        } catch (InterruptedException e) {
            interrupted = true;
            readersStopped = false;
        }
        if (!readersStopped && !DittoeRunner.getLifecycle().wasTimedOut(attemptId)) {
            DittoeRunner.getLifecycle().timeoutWork(
                    attemptId,
                    "Pipeline stream cleanup deadline expired for work " + attemptId);
        }
        boolean cleanupConfirmed = supervisor.cleanupConfirmed() && readersStopped;
        if (interrupted) {
            Thread.currentThread().interrupt();
        }

        String cleanedError = cleanErrorMessage(errorOutput.value());
        int exitCode = process.isAlive() ? -1 : process.exitValue();
        logger.debug("Process {} exited with code {}; cleanedError length={}", pipelineMetadataId, exitCode,
                cleanedError.length());
        return new ExecutionResult(exitCode, cleanedError, cleanupConfirmed);
    }

    /**
     * Captures output stream from child process and logs it through Log4j.
     * This ensures child process logs go through both EFS file appenders and
     * SocketAppender.
     *
     * @param inputStream the input stream to read from (stdout or stderr)
     * @param streamType  the type of stream (for logging context)
     * @param metadataId  the pipeline metadata ID
     */
    private static void captureAndLogStream(java.io.InputStream inputStream,
                                            String metadataId,
                                            Instrumentation instrumentation,
                                            Map<String, String> logContext) {
        applyThreadContext(logContext);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(ENGINE_INSTRUMENTATION_PREFIX)) {
                    instrumentation.handleEngineEvent(
                            metadataId,
                            line.substring(ENGINE_INSTRUMENTATION_PREFIX.length()));
                    continue;
                }
                logger.info("[{}] {}", metadataId, line);
            }
            logger.debug("Stdout stream ended for pipeline {}", metadataId);
        } catch (IOException e) {
            logger.error("Error capturing stdout stream for pipeline {}: {}", metadataId, e.getMessage(), e);
        } finally {
            ThreadContext.clearAll();
        }
    }

    /**
     * Retrieves the pipeline execution ID from the instrumentation object.
     */
    private static String getPipelineExecutionId(String metadataId, Instrumentation instrumentation) {
        logger.debug("getPipelineExecutionId() for metadataId={}", metadataId);
        return instrumentation.getPipelineInstrumentations().stream()
                .filter(p -> p.getMetadataId().equals(metadataId))
                .findFirst()
                .map(p -> {
                    String execId = p.getExecutionId();
                    logger.debug("Found executionId={} for metadataId={}", execId, metadataId);
                    return execId;
                })
                .orElseGet(() -> {
                    logger.warn("No execution instrumentation found for metadataId={}", metadataId);
                    return "";
                });
    }

    /**
     * Counts the number of CSV records in the error file by properly parsing CSV
     * format.
     * This handles multi-line records correctly unlike simple line counting.
     */
    private static int countCsvRecords(String csvFilePath) throws IOException {
        int recordCount = 0;
        boolean inQuotes = false;
        boolean hasHeader = false;

        try (BufferedReader reader = Files.newBufferedReader(Paths.get(csvFilePath))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!hasHeader) {
                    // Skip header row
                    hasHeader = true;
                    continue;
                }

                // Check if this line starts a new record or continues a multi-line record
                for (char c : line.toCharArray()) {
                    if (c == '"') {
                        inQuotes = !inQuotes;
                    }
                }

                // If we're not inside quotes at the end of the line, this completes a record
                if (!inQuotes) {
                    recordCount++;
                }
            }
        }

        return recordCount;
    }

    /**
     * Captures the error stream from the process and appends it to the provided
     * bounded diagnostic tail. Every line is still sent to the configured logger.
     */
    private static void captureErrorStream(Process process,
                                           String pipelineMetadataId,
                                           Map<String, String> logContext,
                                           BoundedDiagnosticTail errorOutput) {
        logger.debug("captureErrorStream() starting");
        applyThreadContext(logContext);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                errorOutput.appendLine(line);
                logger.error("[{}] {}", pipelineMetadataId, line);
            }
            logger.debug("captureErrorStream() completed; retained length={}", errorOutput.value().length());
        } catch (IOException e) {
            logger.error("Error capturing error stream: {}", e.getMessage(), e);
        } finally {
            ThreadContext.clearAll();
        }
    }

    private static void applyThreadContext(Map<String, String> logContext) {
        ThreadContext.clearAll();
        if (logContext != null && !logContext.isEmpty()) {
            ThreadContext.putAll(logContext);
        }
    }

    private static void pruneOwnedArtifacts(String activeMetadataId) {
        Config config = ConfigUtils.getConfig();
        RunnerArtifactRetention retention = new RunnerArtifactRetention(
                config.getRunnerArtifactRetentionCount(),
                Duration.ofDays(config.getRunnerArtifactRetentionDays()));
        try {
            retention.prune(Path.of(config.getRunnerWorkingDirectory()), activeMetadataId);
        } catch (IOException | IllegalStateException e) {
            logger.warn("Could not prune completed runner artifacts: {}", e.getMessage());
        }
    }

    /**
     * Cleans the captured error message by removing any unwanted parts.
     */
    private static String cleanErrorMessage(String errorMessage) {
        logger.debug("cleanErrorMessage() raw length={}", errorMessage == null ? 0 : errorMessage.length());
        if (errorMessage == null) {
            return "";
        }
        String cleaned = errorMessage.replaceFirst("NOTE:.*(--add-opens=[^\\s]+?=ALL-UNNAMED\\s)", "").trim();
        logger.debug("cleanErrorMessage() cleaned length={}", cleaned.length());
        return cleaned;
    }

    /**
     * Executes the pipeline Java process using the configured command and working
     * directory.
     */
        private static Process runPipelineJavaProcess(
            String pipelineMetadataId,
            String pipelineRuntimeKey,
            String efsPipelinesDirectory,
            String startTime) throws IOException {
        logger.debug("runPipelineJavaProcess() for metadataId={}", pipelineMetadataId);
        Config config = ConfigUtils.getConfig();
        Files.createDirectories(Paths.get(efsPipelinesDirectory));

        ProcessBuilder builder = new ProcessBuilder();
        builder.redirectErrorStream(false);
        Map<String, String> env = builder.environment();
        env.putAll(ConfigUtils.managedEngineEnvironment());
        env.put("INSTRUMENTATION_URI", config.getInstrumentationUri());
        env.put("METADATA_REPOSITORY_URI", config.getMetadataRepositoryUri());
        env.put("PIPELINE_THREADS", String.valueOf(config.getPipelineThreads()));
        DatabaseConfig db = config.getDatabaseDetails();
        env.put("EA_DB_HOST", db.getServerName());
        env.put("EA_DB_PORT", String.valueOf(db.getPortNumber()));
        env.put("EA_DB_USER", db.getUsername());
        env.put("EA_DB_PASSWORD", db.getPassword());
        env.put("EA_DB_NAME", db.getDatabaseName());
        env.put("SECRET_KEY", db.getSecretKey());
        env.put("INSTRUMENTATION_SERVICE_TYPE", "runner");
        Path baseDir = Paths.get(efsPipelinesDirectory).toAbsolutePath().normalize();
        env.put("BASE_DIR", baseDir.toString());
        String jdkOpts = String.join(" ",
                "--add-exports=java.base/jdk.internal.ref=ALL-UNNAMED",
                "--add-exports=java.base/sun.nio.ch=ALL-UNNAMED",
                "--add-exports=jdk.unsupported/sun.misc=ALL-UNNAMED",
                "--add-exports=jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED",
                "--add-opens=jdk.compiler/com.sun.tools.javac=ALL-UNNAMED",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.nio=ALL-UNNAMED",
                "--add-opens=java.base/java.time=ALL-UNNAMED");
        env.put("JDK_JAVA_OPTIONS", jdkOpts);

        List<String> command = getRunCommand(
                pipelineMetadataId,
                pipelineRuntimeKey,
                resolveRunnerArtifact());
        builder.command(command);
        builder.directory(new File(config.getRunnerWorkingDirectory()));
        logger.debug("Starting process with command: {}", String.join(" ", command));
        return builder.start();
    }

    /**
     * Constructs the command to run the pipeline Java process.
     */
    static List<String> getRunCommand(
            String pipelineMetadataId,
            String pipelineRuntimeKey,
            Path runnerArtifact) {
        logger.debug("getRunCommand() for metadataId={}", pipelineMetadataId);
        Long configuredHeapMb = configuredHeapMb();
        OperatingSystemMXBean osBean = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
        long totalMemMB = osBean.getTotalMemorySize() / (1024 * 1024);
        long heapMB;
        if (configuredHeapMb != null) {
            heapMB = boundedChildHeapMb(totalMemMB, configuredHeapMb, configuredHeapPercent());
            logger.info("Memory: total={}MB, configured heap override={}MB", totalMemMB, heapMB);
        } else if (configuredHeapPercent() != null) {
            heapMB = boundedChildHeapMb(totalMemMB, null, configuredHeapPercent());
            logger.info("Memory: total={}MB, configured child heap={} percent, heap={}MB",
                    totalMemMB, configuredHeapPercent(), heapMB);
        } else {
            // Reserve memory for dittoe-runner (~200MB), OS, and native overhead (~300MB)
            long reservedMB = 512;
            long availableForHeap = Math.max(totalMemMB - reservedMB, 256);
            heapMB = (long) (availableForHeap * 0.75);
            logger.info("Memory: total={}MB, reserved={}MB, heap={}MB", totalMemMB, reservedMB, heapMB);
        }
        String heapArg = heapMB + "M";

        List<String> cmd = new ArrayList<>();
        cmd.add("java");
        cmd.add("-server");
        cmd.add("-Xms" + heapArg);
        cmd.add("-Xmx" + heapArg);
        cmd.add("-XX:+UseG1GC");
        cmd.add("-XX:+TieredCompilation");
        cmd.add("-cp");
        cmd.add(requireRunnerArtifact(runnerArtifact).toString());
        cmd.add("com.everyarrow.dittoe.pipelines.execution.Driver");
        cmd.add("-p");
        cmd.add(pipelineRuntimeKey);

        logger.debug("Constructed command of length {}", cmd.size());
        return cmd;
    }

    private static Path resolveRunnerArtifact() {
        try {
            return requireRunnerArtifact(Path.of(
                    RunPipelineHandler.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Could not resolve the DITTOE Runner artifact", e);
        }
    }

    private static Path requireRunnerArtifact(Path runnerArtifact) {
        if (runnerArtifact == null) {
            throw new IllegalStateException("DITTOE Runner artifact path is required");
        }
        Path resolved = runnerArtifact.toAbsolutePath().normalize();
        if (!Files.isRegularFile(resolved)) {
            throw new IllegalStateException("DITTOE Runner artifact is not a file: " + resolved);
        }
        return resolved;
    }

    static String safeRuntimeKey(String pipelineMetadataId) {
        if (pipelineMetadataId == null || pipelineMetadataId.isBlank()
                || !pipelineMetadataId.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("Unsafe pipeline metadata id");
        }
        return pipelineMetadataId;
    }

    private static Long configuredHeapMb() {
        for (String key : List.of("DITTOE_ENGINE_HEAP_MB")) {
            String value = System.getenv(key);
            if (value == null || value.isBlank()) {
                continue;
            }
            try {
                return Long.parseLong(value.trim());
            } catch (NumberFormatException e) {
                logger.warn("Ignoring invalid {} value '{}'", key, value);
            }
        }
        return null;
    }

    private static Long configuredHeapPercent() {
        String value = System.getenv("DITTOE_ENGINE_HEAP_PERCENT");
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            long percent = Long.parseLong(value.trim());
            if (percent < 1 || percent > 70) {
                logger.warn("Ignoring DITTOE_ENGINE_HEAP_PERCENT outside 1..70: {}", value);
                return null;
            }
            return percent;
        } catch (NumberFormatException e) {
            logger.warn("Ignoring invalid DITTOE_ENGINE_HEAP_PERCENT value '{}'", value);
            return null;
        }
    }

    static long boundedChildHeapMb(long totalMemoryMb, Long configuredMb, Long configuredPercent) {
        long maximumChildHeapMb = Math.max(128L, totalMemoryMb * 70L / 100L);
        long requested = configuredMb != null
                ? configuredMb
                : totalMemoryMb * (configuredPercent == null ? 50L : configuredPercent) / 100L;
        return Math.min(Math.max(requested, 128L), maximumChildHeapMb);
    }

    static ExecutionSummary loadExecutionSummary(
            String efsPipelinesDirectory,
            String pipelineRuntimeKey,
            String startTime) {
        Path summaryPath = Paths.get(efsPipelinesDirectory, pipelineRuntimeKey, startTime, "summary.json");
        if (!Files.exists(summaryPath)) {
            logger.debug("Execution summary not found at {}", summaryPath);
            return null;
        }

        try {
            JsonObject json = com.google.gson.JsonParser.parseString(Files.readString(summaryPath)).getAsJsonObject();
            return new ExecutionSummary(
                    getLong(json, "rowsRead"),
                    getLong(json, "rowsWritten"),
                    getLong(json, "errorRowCount"),
                    json.deepCopy());
        } catch (Exception e) {
            logger.warn("Failed to parse execution summary at {}: {}", summaryPath, e.getMessage());
            return null;
        }
    }

    private static long getLong(JsonObject json, String key) {
        JsonElement value = json.get(key);
        if (value == null || value.isJsonNull()) {
            return 0L;
        }
        try {
            return value.getAsLong();
        } catch (Exception e) {
            return 0L;
        }
    }

    private static boolean hasRowErrors(ExecutionSummary summary) {
        return summary != null && summary.errorRows() > 0;
    }

    private static boolean shouldFailBecauseAllRowsErrored(ExecutionSummary summary) {
        return summary != null
                && summary.errorRows() > 0
                && summary.rowsWritten() == 0
                && summary.rowsRead() > 0;
    }

    private static String buildAllRowsErroredMessage(ExecutionSummary summary) {
        return String.format(
                "Pipeline processed %d rows, wrote 0 rows, and errored %d rows.",
                summary.rowsRead(),
                summary.errorRows());
    }

    private static String buildCompletedWithErrorsMessage(boolean hasErrorCsv, ExecutionSummary summary) {
        if (summary == null) {
            return hasErrorCsv
                    ? "Pipeline completed but errors were found. See CSV file for details."
                    : "Pipeline completed with row errors.";
        }

        String suffix = hasErrorCsv ? " See CSV file for details." : "";
        return String.format(
                "Pipeline completed with errors. Rows written: %d, errored: %d.%s",
                summary.rowsWritten(),
                summary.errorRows(),
                suffix);
    }

    record ExecutionSummary(long rowsRead, long rowsWritten, long errorRows, JsonObject statistics) {
    }

    private static void prepareEngineInstrumentationMetadata(
            String efsPipelinesDirectory,
            String pipelineRuntimeKey,
            String startTime) throws IOException {
        Path pmdPath = Paths.get(efsPipelinesDirectory, pipelineRuntimeKey, "pmd.json");
        if (!Files.exists(pmdPath)) {
            logger.warn("PMD file not found at {}; engine instrumentation metadata was not stamped", pmdPath);
            return;
        }

        JsonObject pmd = com.google.gson.JsonParser.parseString(Files.readString(pmdPath)).getAsJsonObject();
        JsonObject instrumentationBehavior = getOrCreateInstrumentationBehavior(pmd);
        JsonObject properties = instrumentationBehavior.has("properties") && instrumentationBehavior.get("properties").isJsonObject()
                ? instrumentationBehavior.getAsJsonObject("properties")
                : new JsonObject();

        properties.addProperty("startTime", startTime);
        instrumentationBehavior.add("properties", properties);

        Files.writeString(pmdPath, pmd.toString());
        logger.info("Stamped engine instrumentation metadata into {}", pmdPath);
    }

    private static JsonObject getOrCreateInstrumentationBehavior(JsonObject pmd) {
        JsonArray behaviors;
        if (pmd.has("behaviors") && pmd.get("behaviors").isJsonArray()) {
            behaviors = pmd.getAsJsonArray("behaviors");
        } else {
            behaviors = new JsonArray();
            pmd.add("behaviors", behaviors);
        }

        for (JsonElement behaviorElement : behaviors) {
            if (!behaviorElement.isJsonObject()) {
                continue;
            }
            JsonObject behavior = behaviorElement.getAsJsonObject();
            if (behavior.has("behaviorType") && "Instrumentation".equals(behavior.get("behaviorType").getAsString())) {
                return behavior;
            }
        }

        JsonObject behavior = new JsonObject();
        behavior.addProperty("name", "Instrumentation");
        behavior.addProperty("behaviorType", "Instrumentation");
        behavior.addProperty("description", "Pipeline instrumentation");
        behavior.add("properties", new JsonObject());
        behaviors.add(behavior);
        return behavior;
    }

    /**
     * Builds the Instrumentation object from the incoming JSON message.
     */
    private static Instrumentation buildInstrumentation(JsonObject body) {
        logger.debug("buildInstrumentation() parsing instrumentation section");
        String groupId = body.get("pipelineMetadataGroupId").getAsString();
        Instrumentation instrumentation = new Instrumentation(groupId);
        instrumentation.setProjectId(body.get("projectId").getAsString());

        JsonObject instr = body.get("instrumentation").getAsJsonObject();
        instrumentation.setCustomerId(instr.get("customerId").getAsString());
        instrumentation.setUserId(instr.get("userId").getAsString());
        instrumentation.initializeEventClient(selectInstrumentationApiKey(instr));
        instrumentation.setGroupInstrumentationId(instr.get("pipelineGroupInstrumentationId").getAsString());
        instrumentation.setGroupExecutionId(instr.get("pipelineGroupExecutionId").getAsString());

        JsonArray pipelines = instr.get("pipelines").getAsJsonArray();
        for (JsonElement elem : pipelines) {
            JsonObject piObj = elem.getAsJsonObject();
            String metaId = piObj.get("metadataId").getAsString();
            String instrId = piObj.get("instrumentationId").getAsString();
            String execId = piObj.get("executionId").isJsonNull() ? null : piObj.get("executionId").getAsString();

            Pipeline pipeline = new Pipeline(metaId, instrId, execId);
            for (JsonElement tElem : piObj.get("tasks").getAsJsonArray()) {
                JsonObject tObj = tElem.getAsJsonObject();
                String name = tObj.get("name").getAsString();
                String taskInstrId = tObj.get("instrumentationId").getAsString();
                String taskExecId = tObj.get("executionId").isJsonNull() ? null : tObj.get("executionId").getAsString();
                pipeline.getTasks().put(name, new Task(taskInstrId, taskExecId));
            }
            instrumentation.getPipelineInstrumentations().add(pipeline);
        }

        logger.debug("buildInstrumentation() completed with {} pipelines",
                instrumentation.getPipelineInstrumentations().size());
        return instrumentation;
    }

    private static String selectInstrumentationApiKey(JsonObject instrumentation) {
        String instrumentationUri = ConfigUtils.getConfig().getInstrumentationUri();
        if (usesEventManagerInstrumentationRoute(instrumentationUri)) {
            return getOptionalString(instrumentation, "userDatamoverApiKey");
        }
        String perchApiKey = getOptionalString(instrumentation, "userPerchApiKey");
        return perchApiKey != null && !perchApiKey.isBlank()
                ? perchApiKey
                : getOptionalString(instrumentation, "userDatamoverApiKey");
    }

    private static boolean usesEventManagerInstrumentationRoute(String instrumentationUri) {
        if (instrumentationUri == null) {
            return false;
        }
        return instrumentationUri.contains("/ea-console/")
                || instrumentationUri.contains("/everyarrow-console-service-1.0/");
    }

    private static String getOptionalString(JsonObject object, String propertyName) {
        if (object == null || !object.has(propertyName) || object.get(propertyName).isJsonNull()) {
            return null;
        }
        String value = object.get(propertyName).getAsString();
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * Private class representing the result of executing the pipeline process.
     */
    private record ExecutionResult(int exitCode, String errorMessage, boolean cleanupConfirmed) {
    }
}
