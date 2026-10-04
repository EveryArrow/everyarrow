package com.everyarrow.dittoe.swarm.runner;

import com.everyarrow.dittoe.swarm.runner.config.Config;
import com.everyarrow.dittoe.swarm.runner.utils.ConfigUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the RoutingAppender-based Log4jConfig.
 *
 * Uses @TempDir so all file I/O goes to an OS-provided temp directory
 * (no real EFS needed).
 *
 * Disabled in CI because the socket appender tries to connect to
 * a private EC2 IP that doesn't exist outside the mesh.
 */
@DisabledIfEnvironmentVariable(named = "CI", matches = "true")
class Log4jConfigTest {

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        // Reset Log4jConfig so initialize() can be called fresh
        Log4jConfig.resetForTesting();

        // Inject a minimal Config with a dummy socket address
        Config cfg = new Config();
        ConfigUtils.setConfig(cfg);
    }

    @AfterEach
    void tearDown() {
        ThreadContext.clearAll();
        LogManager.shutdown();
        Log4jConfig.resetForTesting();
    }

    // ------------------------------------------------------------------
    // 1) Idempotent initialization
    // ------------------------------------------------------------------
    @Test
    void initialize_isIdempotent() {
        assertDoesNotThrow(() -> {
            Log4jConfig.initialize();
            Log4jConfig.initialize(); // second call should be a no-op
        });
    }

    // ------------------------------------------------------------------
    // 2) RoutingAppender writes to the directory specified in ThreadContext
    // ------------------------------------------------------------------
    @Test
    void routingAppender_writesToCorrectDirectory() throws IOException {
        Log4jConfig.initialize();

        String logDir = tempDir.resolve("pipeline-A").toString();
        Files.createDirectories(Path.of(logDir));

        ThreadContext.put("logDirectory", logDir);
        ThreadContext.put("pipelineMetadataId", "meta-1");
        ThreadContext.put("pipelineExecutionId", "exec-1");
        ThreadContext.put("groupExecutionId", "group-1");
        ThreadContext.put("orchestrationId", "orch-1");
        ThreadContext.put("customerId", "cust-1");

        Logger logger = LogManager.getLogger(Log4jConfigTest.class);
        String marker = "HELLO_FROM_PIPELINE_A_" + System.nanoTime();
        logger.info(marker);

        // The RoutingAppender should have created dittoe-engine.log in logDir
        Path logFile = Path.of(logDir, "dittoe-engine.log");
        assertTrue(Files.exists(logFile), "Expected log file to be created at: " + logFile);

        String content = Files.readString(logFile);
        assertTrue(content.contains(marker),
                "Log file should contain the marker message. File content:\n" + content);
    }

    // ------------------------------------------------------------------
    // 3) Concurrent pipelines write to separate files (no cross-talk)
    // ------------------------------------------------------------------
    @Test
    void concurrentPipelines_writeToSeparateFiles() throws Exception {
        Log4jConfig.initialize();

        Path dirA = tempDir.resolve("pipeline-A-concurrent");
        Path dirB = tempDir.resolve("pipeline-B-concurrent");
        Files.createDirectories(dirA);
        Files.createDirectories(dirB);

        String markerA = "MARKER_A_" + System.nanoTime();
        String markerB = "MARKER_B_" + System.nanoTime();

        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch goLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(2);

        // Thread A
        Thread threadA = new Thread(() -> {
            ThreadContext.put("logDirectory", dirA.toString());
            ThreadContext.put("pipelineMetadataId", "metaA");
            ThreadContext.put("pipelineExecutionId", "execA");
            ThreadContext.put("groupExecutionId", "groupA");
            ThreadContext.put("orchestrationId", "orchA");
            ThreadContext.put("customerId", "custA");

            readyLatch.countDown();
            try {
                goLatch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }

            Logger logger = LogManager.getLogger("PipelineA");
            logger.info(markerA);

            ThreadContext.clearAll();
            doneLatch.countDown();
        });

        // Thread B
        Thread threadB = new Thread(() -> {
            ThreadContext.put("logDirectory", dirB.toString());
            ThreadContext.put("pipelineMetadataId", "metaB");
            ThreadContext.put("pipelineExecutionId", "execB");
            ThreadContext.put("groupExecutionId", "groupB");
            ThreadContext.put("orchestrationId", "orchB");
            ThreadContext.put("customerId", "custB");

            readyLatch.countDown();
            try {
                goLatch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }

            Logger logger = LogManager.getLogger("PipelineB");
            logger.info(markerB);

            ThreadContext.clearAll();
            doneLatch.countDown();
        });

        threadA.start();
        threadB.start();
        readyLatch.await(5, TimeUnit.SECONDS); // both threads ready
        goLatch.countDown(); // fire!
        doneLatch.await(10, TimeUnit.SECONDS); // wait for completion

        // Verify isolation
        Path logA = dirA.resolve("dittoe-engine.log");
        Path logB = dirB.resolve("dittoe-engine.log");

        assertTrue(Files.exists(logA), "Pipeline A log file not created");
        assertTrue(Files.exists(logB), "Pipeline B log file not created");

        String contentA = Files.readString(logA);
        String contentB = Files.readString(logB);

        assertTrue(contentA.contains(markerA), "Pipeline A log should contain markerA");
        assertFalse(contentA.contains(markerB), "Pipeline A log should NOT contain markerB (cross-talk!)");

        assertTrue(contentB.contains(markerB), "Pipeline B log should contain markerB");
        assertFalse(contentB.contains(markerA), "Pipeline B log should NOT contain markerA (cross-talk!)");
    }

    // ------------------------------------------------------------------
    // 4) Error log routing
    // ------------------------------------------------------------------
    @Test
    void routingAppender_errorLogsSeparateFile() throws IOException {
        Log4jConfig.initialize();

        String logDir = tempDir.resolve("pipeline-error-test").toString();
        Files.createDirectories(Path.of(logDir));

        ThreadContext.put("logDirectory", logDir);
        ThreadContext.put("pipelineMetadataId", "meta-err");
        ThreadContext.put("pipelineExecutionId", "exec-err");
        ThreadContext.put("groupExecutionId", "group-err");
        ThreadContext.put("orchestrationId", "orch-err");
        ThreadContext.put("customerId", "cust-err");

        Logger logger = LogManager.getLogger(Log4jConfigTest.class);
        String errorMarker = "CRITICAL_ERROR_" + System.nanoTime();
        logger.error(errorMarker);

        Path errorFile = Path.of(logDir, "dittoe-engine.error.log");
        assertTrue(Files.exists(errorFile), "Error log file should be created");

        String errorContent = Files.readString(errorFile);
        assertTrue(errorContent.contains(errorMarker),
                "Error log file should contain the error marker");
    }

    @Test
    void childThreadWithCopiedContext_writesToSamePipelineFiles() throws Exception {
        Log4jConfig.initialize();

        String logDir = tempDir.resolve("pipeline-child-context").toString();
        Files.createDirectories(Path.of(logDir));

        ThreadContext.put("logDirectory", logDir);
        ThreadContext.put("pipelineMetadataId", "meta-child");
        ThreadContext.put("pipelineExecutionId", "exec-child");
        ThreadContext.put("groupExecutionId", "group-child");
        ThreadContext.put("orchestrationId", "orch-child");
        ThreadContext.put("customerId", "cust-child");

        Map<String, String> contextCopy = ThreadContext.getImmutableContext();
        String infoMarker = "CHILD_INFO_" + System.nanoTime();
        String errorMarker = "CHILD_ERROR_" + System.nanoTime();

        Thread child = new Thread(() -> {
            ThreadContext.putAll(contextCopy);
            Logger logger = LogManager.getLogger("ChildLogger");
            logger.info(infoMarker);
            logger.error(errorMarker);
            ThreadContext.clearAll();
        });

        child.start();
        child.join();

        Path infoLog = Path.of(logDir, "dittoe-engine.log");
        Path errorLog = Path.of(logDir, "dittoe-engine.error.log");

        assertTrue(Files.exists(infoLog), "Expected info log file to be created");
        assertTrue(Files.exists(errorLog), "Expected error log file to be created");
        assertTrue(Files.readString(infoLog).contains(infoMarker),
                "Expected child thread info message in info log");
        assertTrue(Files.readString(errorLog).contains(errorMarker),
                "Expected child thread error message in error log");
    }
}
