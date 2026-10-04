package com.everyarrow.dittoe.io;

import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import com.everyarrow.dittoe.utility.retry.Retry;
import org.everyarrow.dittoe.schema.Resource;

import java.util.Map;
import java.util.Optional;

/**
 * Shared operational contract for all server connectors.
 */
public interface ServerConnector extends AutoCloseable {
    Retry getRetry();

    Resource getResource();

    void setResource(Resource resource);

    Map<String, String> getConnectionDetails();

    /** Initialize the connection only; pipeline execution owns reader/writer initialization. */
    void init() throws ExecutionException;

    /** Read-only connectivity probe. Throw on failure or unsupported testing; never report false success. */
    void testConnection();

    /**
     * Check connector-specific prerequisites for an existing pipeline resource, without writes.
     * Called after initialization and connection testing, before execution. The default declares
     * no additional resource prerequisites; it does not replace the mandatory connection probe.
     */
    default void validateResourcePrerequisites(Resource resource) {
    }

    /** Role-aware read-only validation. Source validation must never permit creating prerequisites. */
    default void validateResourcePrerequisites(Resource resource, boolean source) {
        validateResourcePrerequisites(resource);
    }

    /** Prepare explicitly opted-in target prerequisites after every connection passes validation. */
    default void prepareTargetResource(Resource resource) {
        // Connectors without prerequisite creation have no preparation work.
    }

    default Optional<Reader> getReaderOption() {
        return Optional.empty();
    }

    default Optional<Writer> getWriterOption() {
        return Optional.empty();
    }

    default Reader requireReader() {
        return getReaderOption().orElseThrow(() ->
                new UnsupportedOperationException("Read operations are not supported by this server instance"));
    }

    default Writer requireWriter() {
        return getWriterOption().orElseThrow(() ->
                new UnsupportedOperationException("Write operations are not supported by this server instance"));
    }

    default boolean supportsRead() {
        return getReaderOption().isPresent();
    }

    default boolean supportsWrite() {
        return getWriterOption().isPresent();
    }
}
