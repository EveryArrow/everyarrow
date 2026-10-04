package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class FoundryJsonServiceRegistryWriter {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private FoundryJsonServiceRegistryWriter() {
    }

    public static void write(Path targetPath, List<DbDiscoveredService> services) throws IOException {
        write(targetPath, services, Map.of());
    }

    public static void write(
            Path targetPath,
            List<DbDiscoveredService> services,
            Map<String, JsonObject> requestSchemas) throws IOException {
        Objects.requireNonNull(targetPath, "targetPath is required");
        Objects.requireNonNull(services, "services are required");
        Objects.requireNonNull(requestSchemas, "requestSchemas are required");

        Path normalized = targetPath.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (BufferedWriter writer = Files.newBufferedWriter(
                normalized,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            GSON.toJson(services.stream()
                    .map(service -> registryEntryFor(service, requestSchemas))
                    .toList(), writer);
        }
    }

    private static JsonObject registryEntryFor(
            DbDiscoveredService service,
            Map<String, JsonObject> requestSchemas) {
        JsonObject entry = new JsonObject();
        addIfPresent(entry, "database", service.database());
        addIfPresent(entry, "schema", service.schema());
        addIfPresent(entry, "function", service.function());
        addIfPresent(entry, "serviceType", service.serviceType());
        addIfPresent(entry, "httpMethod", service.httpMethod());
        addIfPresent(entry, "routePath", service.routePath());
        addIfPresent(entry, "description", service.description());
        addIfPresent(entry, "jsonType", service.jsonType());
        JsonObject requestSchema = requestSchemas.get(
                FoundryRequestSchemaGenerator.key(service.schema(), service.function()));
        if (requestSchema != null) {
            entry.add(FoundryRequestSchemas.REGISTRY_PROPERTY, requestSchema.deepCopy());
        }
        if (service.annotations() != null) {
            JsonElement annotations = GSON.toJsonTree(service.annotations());
            if (annotations != null && annotations.isJsonObject()) {
                entry.add("annotations", annotations);
            }
        }
        return entry;
    }

    private static void addIfPresent(JsonObject entry, String property, String value) {
        if (value != null) {
            entry.addProperty(property, value);
        }
    }
}
