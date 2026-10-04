package com.everyarrow.eventengine.plugins.console.domain.logs;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.console.domain.AuthenticationHandler;
import com.everyarrow.eventengine.plugins.console.domain.PostgresHelper;
import com.everyarrow.eventengine.plugins.console.EveryArrowConsolePlugin;
import com.everyarrow.eventengine.plugins.console.model.PerchHelper;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.eventengine.spi.services.RealtimeConnection;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Resolves the EFS file path for pipeline logs based on orchestration and pipeline metadata.
 * Uses engine.execute() for Perch API calls (replacing legacy SDK).
 *
 * Path format may vary between legacy and swarm runner layouts. Prefer explicit
 * execution directories when present and fall back to scanning the pipeline tree.
 */
public class LogFilePathResolver {
    private static final Logger logger = LoggerFactory.getLogger(LogFilePathResolver.class);
    private static final DateTimeFormatter START_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm-ss");
    private static final DateTimeFormatter POSTGRES_TS_FORMATTER = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd HH:mm:ss")
            .optionalStart().appendFraction(ChronoField.MICRO_OF_SECOND, 0, 6, true).optionalEnd()
            .toFormatter();

    private final String efsBasePath;

    public LogFilePathResolver() {
        String path = Environment.getInstance().get("EFS_MOUNT_PATH");
        if (path == null || path.isEmpty()) {
            logger.warn("EFS_MOUNT_PATH not set — log file streaming will be unavailable");
            path = "/tmp/ea-logs";
        }
        this.efsBasePath = path;
    }

    public Path resolveLogFilePath(String orchestrationId, String groupExecutionId, String pipelineId,
                                   String pipelineExecutionId, RealtimeConnection socket)
            throws LogFilePathResolutionException {
        try {
            AuthenticationHandler.SocketAuthData authData = requireAuthenticatedSocket(socket);
            JsonObject pipelineMetadata = this.getPipelineMetadata(
                    pipelineId, orchestrationId, authData.getCustomerId());
            authorizePipelineGroupStatusRoom(groupExecutionId, authData);
            Path pipelinesRoot = PipelineLogPathPolicy.resolveUnder(
                    Paths.get(efsBasePath),
                    "customers",
                    authData.getCustomerId(),
                    "orchestrations",
                    orchestrationId,
                    groupExecutionId,
                    "pipelines");

            String startTime = getExecutionStartTime(pipelineExecutionId, authData);
            Path fullPath = resolveExecutionLogPath(
                    pipelinesRoot,
                    resolvePipelineDirectoryCandidates(pipelineMetadata, pipelineId),
                    pipelineExecutionId,
                    startTime);

            logger.info("Resolved log file path: {}", fullPath);
            return fullPath;

        } catch (Exception e) {
            logger.error("Failed to resolve log file path for pipelineId={}, orchestrationId={}, groupExecutionId={}",
                    pipelineId, orchestrationId, groupExecutionId, e);
            throw new LogFilePathResolutionException("Failed to resolve log file path", e);
        }
    }

    public void authorizePipelineLogRoom(String orchestrationId, String groupExecutionId, String pipelineId,
                                         String pipelineExecutionId, RealtimeConnection socket) throws Exception {
        AuthenticationHandler.SocketAuthData authData = requireAuthenticatedSocket(socket);
        getPipelineMetadata(pipelineId, orchestrationId, authData.getCustomerId());
        authorizePipelineGroupStatusRoom(groupExecutionId, authData);
        getExecutionStartTime(pipelineExecutionId, authData);
        PipelineLogPathPolicy.resolveUnder(
                Paths.get(efsBasePath),
                "customers",
                authData.getCustomerId(),
                "orchestrations",
                orchestrationId,
                groupExecutionId,
                "pipelines");
    }

    public void authorizePipelineGroupStatusRoom(
            String groupExecutionId,
            RealtimeConnection socket) throws Exception {
        authorizePipelineGroupStatusRoom(groupExecutionId, requireAuthenticatedSocket(socket));
    }

    private void authorizePipelineGroupStatusRoom(String groupExecutionId, AuthenticationHandler.SocketAuthData authData)
            throws Exception {
        getExecutionStartTime(groupExecutionId, authData);
    }

    private JsonObject getPipelineMetadata(
            String pipelineId,
            String orchestrationId,
            String customerId) throws Exception {
        Engine engine = EveryArrowConsolePlugin.getEngine();
        JsonObject result = new PostgresHelper(engine).getPipelineMetadataForGroup(
                pipelineId, orchestrationId, customerId);

        if (result.has("pipeline_metadata")) {
            return result.get("pipeline_metadata").getAsJsonObject();
        }
        throw new ServiceCallHandlerException("No pipeline metadata found for pipelineId: " + pipelineId);
    }

    /**
     * Fetches execution start time via engine.execute() (replaces PerchAPIHelper.getInstrumentExecutions).
     */
    private String getExecutionStartTime(String pipelineExecutionId, AuthenticationHandler.SocketAuthData authData) throws Exception {
        Engine engine = EveryArrowConsolePlugin.getEngine();

        JsonObject params = authData.toPerchParams();
        JsonArray ids = new JsonArray();
        ids.add(pipelineExecutionId);
        params.add("ids", ids);

        ServiceCall call = new ServiceCall(engine);
        call.setType("get_instrument_executions");
        call.setParams(params);

        JsonObject result = new PerchHelper().executeObject(call, "get_instrument_executions", params);

        String startTimeStr = null;
        if (result.has("data") && result.get("data").isJsonArray()
                && !result.getAsJsonArray("data").isEmpty()) {
            JsonObject first = result.getAsJsonArray("data").get(0).getAsJsonObject();
            if (first.has("startTime")) startTimeStr = first.get("startTime").getAsString();
            else if (first.has("start_time")) startTimeStr = first.get("start_time").getAsString();
        }

        if (startTimeStr == null || startTimeStr.isEmpty()) {
            throw new SecurityAccessDeniedException(
                    "Pipeline execution is not visible to the authenticated customer: " + pipelineExecutionId);
        }

        return startTimeStr;
    }

    private AuthenticationHandler.SocketAuthData requireAuthenticatedSocket(RealtimeConnection socket) {
        if (socket == null) {
            throw new SecurityAccessDeniedException("Authenticated socket is required");
        }
        AuthenticationHandler.SocketAuthData authData = AuthenticationHandler.getAuthData(socket.getId());
        if (authData == null || authData.getCustomerId() == null || authData.getCustomerId().isBlank()) {
            throw new SecurityAccessDeniedException("Authenticated customer scope is required for pipeline log rooms");
        }
        return authData;
    }

    private Path resolveExecutionLogPath(Path pipelinesRoot,
                                         List<String> pipelineDirectoryCandidates,
                                         String pipelineExecutionId,
                                         String startTime)
            throws IOException, ServiceCallHandlerException {
        if (!Files.isDirectory(pipelinesRoot)) {
            throw new ServiceCallHandlerException("Pipeline log root does not exist: " + pipelinesRoot);
        }

        List<Path> searchedDirectories = new ArrayList<>();
        for (Path pipelineDirectory : resolvePipelineDirectories(pipelinesRoot, pipelineDirectoryCandidates)) {
            searchedDirectories.add(pipelineDirectory);

            Path futureLogPath = null;
            for (Path candidate : explicitLogCandidates(pipelineDirectory, pipelineExecutionId, startTime)) {
                if (Files.exists(candidate)) {
                    return candidate;
                }

                Path parent = candidate.getParent();
                if (futureLogPath == null && parent != null && Files.isDirectory(parent)) {
                    futureLogPath = candidate;
                }
            }

            if (futureLogPath != null) {
                logger.info("Resolved future log file path before log creation: {}", futureLogPath);
                return futureLogPath;
            }
        }

        try (Stream<Path> children = Files.walk(pipelinesRoot, 5)) {
            List<Path> executionDirectories = children
                .filter(Files::isDirectory)
                .filter(path -> PipelineLogPathPolicy.isContained(pipelinesRoot, path))
                .filter(path -> pipelineExecutionId.equals(path.getFileName().toString()))
                .sorted(Comparator.comparingLong(this::lastModifiedTime).reversed())
                .toList();

            if (!executionDirectories.isEmpty()) {
            Path resolvedPath = executionDirectories.get(0).resolve("dittoe-engine.log");
            logger.info("Falling back to discovered execution directory for execution {}: {}",
                pipelineExecutionId, resolvedPath);
            return resolvedPath;
            }
        }

        try (Stream<Path> children = Files.walk(pipelinesRoot, 5)) {
            List<Path> candidates = children
                    .filter(Files::isRegularFile)
                    .filter(path -> PipelineLogPathPolicy.isContained(pipelinesRoot, path))
                    .filter(path -> "dittoe-engine.log".equals(path.getFileName().toString()))
                    .filter(path -> path.toString().contains(pipelineExecutionId))
                    .sorted(Comparator.comparingLong(this::lastModifiedTime).reversed())
                    .toList();

            if (!candidates.isEmpty()) {
                logger.info("Falling back to discovered log file for execution {}: {}",
                        pipelineExecutionId, candidates.get(0));
                return candidates.get(0);
            }
        }

        try (Stream<Path> children = Files.walk(pipelinesRoot, 5)) {
            List<Path> candidates = children
                    .filter(Files::isRegularFile)
                    .filter(path -> PipelineLogPathPolicy.isContained(pipelinesRoot, path))
                    .filter(path -> "dittoe-engine.log".equals(path.getFileName().toString()))
                    .sorted(Comparator.comparingLong(this::lastModifiedTime).reversed())
                    .toList();

            if (!candidates.isEmpty()) {
                logger.warn("Falling back to most recent log file under {} after exact match failed: {}",
                        pipelinesRoot, candidates.get(0));
                return candidates.get(0);
            }
        }

        throw new ServiceCallHandlerException(
                "No log file found for pipelineExecutionId " + pipelineExecutionId + " under " + searchedDirectories);
    }

    private List<Path> resolvePipelineDirectories(Path pipelinesRoot, List<String> pipelineDirectoryCandidates)
            throws IOException {
        List<Path> directories = new ArrayList<>();
        for (String candidate : pipelineDirectoryCandidates) {
            if (!PipelineLogPathPolicy.isSafeSegment(candidate)) {
                continue;
            }

            Path pipelineDirectory = PipelineLogPathPolicy.resolveChild(pipelinesRoot, candidate);
            if (Files.isDirectory(pipelineDirectory)) {
                directories.add(pipelineDirectory);
            }
        }

        if (!directories.isEmpty()) {
            return directories;
        }

        try (Stream<Path> children = Files.list(pipelinesRoot)) {
            return children
                    .filter(Files::isDirectory)
                    .filter(path -> PipelineLogPathPolicy.isContained(pipelinesRoot, path))
                    .sorted()
                    .toList();
        }
    }

    private List<String> resolvePipelineDirectoryCandidates(JsonObject pipelineMetadata, String pipelineId) {
        List<String> candidates = new ArrayList<>();
        addIfPresent(candidates, pipelineMetadata, "shortName");
        addIfPresent(candidates, pipelineMetadata, "name");
        if (pipelineId != null && !pipelineId.isBlank()) {
            candidates.add(pipelineId);
        }
        return candidates.stream().distinct().toList();
    }

    private void addIfPresent(List<String> candidates, JsonObject pipelineMetadata, String key) {
        if (pipelineMetadata.has(key) && !pipelineMetadata.get(key).isJsonNull()) {
            String value = pipelineMetadata.get(key).getAsString();
            if (!value.isBlank()) {
                candidates.add(value);
            }
        }
    }

    private List<Path> explicitLogCandidates(Path pipelineDirectory, String pipelineExecutionId, String startTime)
            throws ServiceCallHandlerException {
        List<Path> candidates = new ArrayList<>();
        for (String startDir : executionStartTimeCandidates(startTime)) {
            Path basePath = PipelineLogPathPolicy.resolveChild(pipelineDirectory, startDir);
            candidates.add(basePath.resolve("dittoe-engine.log"));
            candidates.add(PipelineLogPathPolicy.resolveChild(basePath, pipelineExecutionId).resolve("dittoe-engine.log"));
        }
        return candidates;
    }

    private List<String> executionStartTimeCandidates(String startTimeStr) throws ServiceCallHandlerException {
        List<String> candidates = new ArrayList<>();
        if (startTimeStr == null || startTimeStr.isBlank()) {
            return candidates;
        }

        candidates.add(startTimeStr);
        String formatted = formatStartTime(startTimeStr);
        if (formatted != null && !formatted.equals(startTimeStr)) {
            candidates.add(formatted);
        }
        return candidates;
    }

    private String formatStartTime(String startTimeStr) throws ServiceCallHandlerException {
        try {
            return parseStartTime(startTimeStr).format(START_TIME_FORMATTER);
        } catch (ServiceCallHandlerException ignored) {
            return null;
        }
    }

    private LocalDateTime parseStartTime(String startTimeStr) throws ServiceCallHandlerException {
        try {
            return LocalDateTime.parse(startTimeStr);
        } catch (Exception ignored) {
        }

        try {
            return LocalDateTime.parse(startTimeStr, POSTGRES_TS_FORMATTER);
        } catch (Exception ignored) {
        }

        try {
            return OffsetDateTime.parse(startTimeStr).toLocalDateTime();
        } catch (Exception ignored) {
        }

        throw new ServiceCallHandlerException("Unable to parse execution start time: " + startTimeStr);
    }

    private long lastModifiedTime(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            logger.debug("Failed to read last modified time for {}", path, e);
            return Long.MIN_VALUE;
        }
    }

    public static class LogFilePathResolutionException extends Exception {
        public LogFilePathResolutionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
