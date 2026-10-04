package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.io.TargetDefinitionException;
import com.everyarrow.dittoe.utility.metadata.PipelineMetadataUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.everyarrow.dittoe.schema.Resource;
import org.everyarrow.dittoe.schema.ServerType;

import java.util.HashSet;
import java.util.Set;

/** All connector policy belongs to IOServer; this service only orders the launch checks. */
public final class SavedRunPreparation {
    @FunctionalInterface
    interface ServerFactory {
        IOServer create(JsonObject resource, JsonObject defaults, boolean source) throws Exception;
    }

    private record ConnectionKey(JsonObject server, JsonObject defaults) { }
    private final ServerFactory servers;

    public SavedRunPreparation() {
        this(SavedRunPreparation::createServer);
    }

    SavedRunPreparation(ServerFactory servers) {
        this.servers = servers;
    }

    public void prepare(JsonArray pipelines) {
        Set<ConnectionKey> checked = new HashSet<>();
        for (JsonElement entry : pipelines) {
            if (!entry.isJsonObject()) {
                throw new IllegalArgumentException("Cannot start orchestration: saved pipeline metadata is incomplete.");
            }
            JsonObject pipeline = entry.getAsJsonObject();
            JsonObject defaults = pipeline.has("globalProperties")
                    ? requiredObject(pipeline, "globalProperties") : new JsonObject();
            validateResource(requiredObject(pipeline, "sourceResourceToProcess"), defaults, "source", checked);
            validateResource(requiredObject(pipeline, "targetResourceToProcess"), defaults, "target", checked);
        }
        // No target is prepared until all source and target validation has succeeded.
        for (JsonElement entry : pipelines) {
            JsonObject pipeline = entry.getAsJsonObject();
            JsonObject defaults = pipeline.has("globalProperties")
                    ? requiredObject(pipeline, "globalProperties") : new JsonObject();
            prepareTarget(requiredObject(pipeline, "targetResourceToProcess"), defaults);
        }
    }

    private void validateResource(JsonObject resource, JsonObject defaults, String role, Set<ConnectionKey> checked) {
        JsonObject serverJson = requiredObject(resource, "server");
        requiredObject(serverJson, "connectionDetails");
        ConnectionKey key = new ConnectionKey(serverJson.deepCopy(), defaults.deepCopy());
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(SavedRunPreparation.class.getClassLoader());
        try (IOServer server = servers.create(resource.deepCopy(), defaults.deepCopy(), "source".equals(role))) {
            server.init();
            if (!checked.contains(key)) {
                server.testConnection();
                checked.add(key);
            }
            // Connection health is shared, but every resource must satisfy its own prerequisites.
            server.validateResourcePrerequisites(server.getResource(), "source".equals(role));
        } catch (TargetDefinitionException exception) {
            throw new IllegalArgumentException("Cannot start orchestration: " + role + " resource: " + exception.getMessage());
        } catch (UnsupportedOperationException exception) {
            throw new IllegalArgumentException("Cannot start orchestration: the " + role
                    + " connector does not support the required validation.");
        } catch (Exception exception) {
            // Provider exceptions can contain credentials and must not cross this boundary.
            throw new IllegalArgumentException("Cannot start orchestration: " + role
                    + " connection or resource validation failed. Check the saved connection and access permissions.");
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private void prepareTarget(JsonObject resource, JsonObject defaults) {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(SavedRunPreparation.class.getClassLoader());
        try (IOServer server = servers.create(resource.deepCopy(), defaults.deepCopy(), false)) {
            server.init();
            server.prepareTargetResource(server.getResource());
        } catch (TargetDefinitionException exception) {
            throw new IllegalArgumentException("Cannot start orchestration: " + exception.getMessage());
        } catch (Exception exception) {
            throw new IllegalArgumentException("Cannot start orchestration: target preparation failed. Check creation settings and permissions.");
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private static IOServer createServer(JsonObject resourceJson, JsonObject defaults, boolean source) {
        JsonObject serverJson = requiredObject(resourceJson, "server");
        String declaredType = serverJson.get("type").getAsString();
        for (ServerType type : ServerType.values()) {
            if (type.name().equalsIgnoreCase(declaredType)) {
                serverJson.addProperty("type", type.name());
                break;
            }
        }
        ServerHelper.decryptConnectionDetails(requiredObject(serverJson, "connectionDetails"));
        ServerHelper.decryptConnectionDetails(defaults);
        // Preserve connector roles without initializing or executing pipeline readers/writers.
        Resource resource = PipelineMetadataUtils.deserializeResource(resourceJson, source,
                PipelineMetadataUtils.deserializeProperties(defaults));
        return (IOServer) resource.getServer();
    }

    private static JsonObject requiredObject(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonObject()) {
            throw new IllegalArgumentException("Cannot start orchestration: saved metadata is missing " + key + ".");
        }
        return parent.getAsJsonObject(key);
    }
}
