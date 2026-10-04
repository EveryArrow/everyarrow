package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FoundryPostmanCollectionGenerator {
    private static final Pattern JSON_FIELD_PATTERN = Pattern.compile("(?:params|p_data)->>?\\'([^\\']+)\\'");
    private static final Pattern RECORDSET_PATTERN = Pattern.compile("json_to_recordset\\([^)]*\\)\\s+AS\\s+x\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private FoundryPostmanCollectionGenerator() {
    }

    public static void writeCollection(List<DbDiscoveredService> endpoints, Path outputFile) throws IOException {
        writeCollection(endpoints, outputFile, Map.of());
    }

    public static void writeCollection(
            List<DbDiscoveredService> endpoints,
            Path outputFile,
            Map<String, JsonObject> requestSchemas) throws IOException {
        Files.createDirectories(outputFile.getParent());
        Files.writeString(outputFile, buildCollection(endpoints, requestSchemas), StandardCharsets.UTF_8);
    }

    private static String buildCollection(
            List<DbDiscoveredService> endpoints,
            Map<String, JsonObject> requestSchemas) {
        JsonObject collection = new JsonObject();

        JsonObject info = new JsonObject();
        info.addProperty("_postman_id", UUID.randomUUID().toString());
        info.addProperty("name", "EveryArrow Foundry Generated API");
        info.addProperty("schema", "https://schema.getpostman.com/json/collection/v2.1.0/collection.json");
        collection.add("info", info);

        JsonArray variables = new JsonArray();
        variables.add(variable("baseUrl", "http://localhost:8080"));
        variables.add(variable("apiKey", ""));
        variables.add(variable("bearerToken", ""));
        collection.add("variable", variables);

        JsonArray items = new JsonArray();
        List<DbDiscoveredService> orderedEndpoints = endpoints.stream()
                .sorted(Comparator.comparing(FoundryPostmanCollectionGenerator::displayName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(FoundryPostmanCollectionGenerator::displayName)
                        .thenComparing(endpoint -> endpoint.httpMethod() == null ? "POST" : endpoint.httpMethod())
                        .thenComparing(endpoint -> endpoint.routePath() == null ? "" : endpoint.routePath()))
                .toList();
        for (DbDiscoveredService endpoint : orderedEndpoints) {
            JsonObject requestSchema = requestSchemas.get(
                    FoundryRequestSchemaGenerator.key(endpoint.schema(), endpoint.function()));
            items.add(buildItem(endpoint, requestSchema));
        }
        collection.add("item", items);

        return new GsonBuilder().setPrettyPrinting().create().toJson(collection);
    }

    private static String displayName(DbDiscoveredService endpoint) {
        return endpoint.function() != null && !endpoint.function().isBlank()
                ? endpoint.function() : endpoint.serviceType() == null ? "" : endpoint.serviceType();
    }

    private static JsonObject buildItem(DbDiscoveredService endpoint, JsonObject requestSchema) {
        JsonObject item = new JsonObject();
        item.addProperty("name", displayName(endpoint));
        if (endpoint.description() != null && !endpoint.description().isBlank()) {
            item.addProperty("description", endpoint.description());
        }

        JsonObject request = new JsonObject();
        String httpMethod = endpoint.httpMethod() == null || endpoint.httpMethod().isBlank()
                ? "POST"
                : endpoint.httpMethod();
        request.addProperty("method", httpMethod);

        JsonArray headers = new JsonArray();
        headers.add(header("Content-Type", "application/json"));
        headers.add(header("x-api-key", "{{apiKey}}"));
        headers.add(header("Authorization", "Bearer {{bearerToken}}"));
        request.add("header", headers);

        JsonArray query = "GET".equalsIgnoreCase(httpMethod)
                ? buildQueryParameters(requestSchema)
                : new JsonArray();
        request.add("url", buildUrl(endpoint.routePath(), query));

        if (!"GET".equalsIgnoreCase(httpMethod)) {
            JsonObject body = new JsonObject();
            body.addProperty("mode", "raw");
            body.addProperty("raw", buildExampleBody(requestSchema, endpoint.definition()));
            JsonObject options = new JsonObject();
            JsonObject raw = new JsonObject();
            raw.addProperty("language", "json");
            options.add("raw", raw);
            body.add("options", options);
            request.add("body", body);
        }

        item.add("request", request);
        return item;
    }

    private static JsonObject buildUrl(String routePath, JsonArray query) {
        String normalized = routePath == null || routePath.isBlank() ? "/" : routePath;
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }

        JsonObject url = new JsonObject();
        url.addProperty("raw", "{{baseUrl}}" + normalized + enabledQueryString(query));

        JsonArray host = new JsonArray();
        host.add("{{baseUrl}}");
        url.add("host", host);

        JsonArray path = new JsonArray();
        for (String segment : normalized.substring(1).split("/")) {
            if (!segment.isBlank()) {
                path.add(segment);
            }
        }
        url.add("path", path);
        if (!query.isEmpty()) {
            url.add("query", query);
        }
        return url;
    }

    private static JsonArray buildQueryParameters(JsonObject requestSchema) {
        JsonObject objectSchema = firstObjectSchema(requestSchema);
        JsonArray query = new JsonArray();
        if (objectSchema == null
                || !objectSchema.has("properties")
                || !objectSchema.get("properties").isJsonObject()) {
            return query;
        }

        Set<String> required = new LinkedHashSet<>();
        if (objectSchema.has("required") && objectSchema.get("required").isJsonArray()) {
            objectSchema.getAsJsonArray("required").forEach(field -> required.add(field.getAsString()));
        }

        for (Map.Entry<String, JsonElement> property
                : objectSchema.getAsJsonObject("properties").entrySet()) {
            JsonElement sample = property.getValue().isJsonObject()
                    ? sampleFromSchema(property.getValue().getAsJsonObject())
                    : null;
            addQuerySamples(query, property.getKey(), sample, !required.contains(property.getKey()));
        }
        return query;
    }

    private static JsonObject firstObjectSchema(JsonObject schema) {
        if (schema == null) {
            return null;
        }
        if (schema.has("oneOf") && schema.get("oneOf").isJsonArray()) {
            for (JsonElement option : schema.getAsJsonArray("oneOf")) {
                if (option.isJsonObject()
                        && "object".equals(sampleType(option.getAsJsonObject()))) {
                    return option.getAsJsonObject();
                }
            }
        }
        return "object".equals(sampleType(schema))
                ? schema
                : null;
    }

    private static void addQuerySamples(JsonArray query, String key, JsonElement sample, boolean disabled) {
        if (sample != null && sample.isJsonArray() && !sample.getAsJsonArray().isEmpty()) {
            sample.getAsJsonArray().forEach(value -> query.add(queryParameter(key, queryValue(value), disabled)));
            if (sample.getAsJsonArray().size() == 1 && sample.getAsJsonArray().get(0).isJsonPrimitive()) {
                query.add(queryParameter(
                        key,
                        secondArraySample(sample.getAsJsonArray().get(0)),
                        disabled));
            }
            return;
        }
        query.add(queryParameter(key, queryValue(sample), disabled));
    }

    private static String secondArraySample(JsonElement first) {
        if (first != null && first.isJsonPrimitive()) {
            if (first.getAsJsonPrimitive().isNumber()) {
                return "1";
            }
            if (first.getAsJsonPrimitive().isBoolean()) {
                return Boolean.toString(!first.getAsBoolean());
            }
            String text = first.getAsString();
            if ("00000000-0000-0000-0000-000000000000".equals(text)) {
                return "11111111-1111-1111-1111-111111111111";
            }
            return text.isEmpty() ? "example" : text + "-2";
        }
        return "{}";
    }

    private static JsonObject queryParameter(String key, String value, boolean disabled) {
        JsonObject parameter = new JsonObject();
        parameter.addProperty("key", key);
        parameter.addProperty("value", value);
        if (disabled) {
            parameter.addProperty("disabled", true);
        }
        return parameter;
    }

    private static String queryValue(JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return "";
        }
        return value.isJsonPrimitive() ? value.getAsString() : value.toString();
    }

    private static String enabledQueryString(JsonArray query) {
        List<String> parameters = new java.util.ArrayList<>();
        for (JsonElement element : query) {
            JsonObject parameter = element.getAsJsonObject();
            if (parameter.has("disabled") && parameter.get("disabled").getAsBoolean()) {
                continue;
            }
            parameters.add(urlEncode(parameter.get("key").getAsString())
                    + "=" + urlEncode(parameter.get("value").getAsString()));
        }
        return parameters.isEmpty() ? "" : "?" + String.join("&", parameters);
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static JsonObject variable(String key, String value) {
        JsonObject variable = new JsonObject();
        variable.addProperty("key", key);
        variable.addProperty("value", value);
        return variable;
    }

    private static JsonObject header(String key, String value) {
        JsonObject header = new JsonObject();
        header.addProperty("key", key);
        header.addProperty("value", value);
        header.addProperty("type", "text");
        return header;
    }

    private static String buildExampleBody(JsonObject requestSchema, String definition) {
        JsonElement sample = sampleFromSchema(requestSchema);
        if (sample == null) {
            sample = inferRecordsetPayload(definition);
        }
        if (sample == null) {
            sample = inferFieldPayload(definition);
        }
        if (sample == null) {
            sample = new JsonObject();
        }
        return new GsonBuilder().setPrettyPrinting().create().toJson(sample);
    }

    private static JsonElement sampleFromSchema(JsonObject schema) {
        if (schema == null) {
            return null;
        }
        if (schema.has("oneOf") && schema.get("oneOf").isJsonArray()
                && !schema.getAsJsonArray("oneOf").isEmpty()) {
            JsonElement first = schema.getAsJsonArray("oneOf").get(0);
            return first.isJsonObject() ? sampleFromSchema(first.getAsJsonObject()) : null;
        }
        if (schema.has("enum") && schema.get("enum").isJsonArray()
                && !schema.getAsJsonArray("enum").isEmpty()) {
            return schema.getAsJsonArray("enum").get(0).deepCopy();
        }

        String type = sampleType(schema);
        if ("object".equals(type)) {
            JsonObject sample = new JsonObject();
            if (schema.has("properties") && schema.get("properties").isJsonObject()) {
                for (Map.Entry<String, JsonElement> property
                        : schema.getAsJsonObject("properties").entrySet()) {
                    JsonElement value = property.getValue().isJsonObject()
                            ? sampleFromSchema(property.getValue().getAsJsonObject())
                            : null;
                    sample.add(property.getKey(), value == null ? new JsonObject() : value);
                }
            }
            return sample;
        }
        if ("array".equals(type)) {
            JsonArray sample = new JsonArray();
            if (schema.has("items") && schema.get("items").isJsonObject()) {
                JsonElement value = sampleFromSchema(schema.getAsJsonObject("items"));
                if (value != null) {
                    sample.add(value);
                }
            }
            return sample;
        }
        if ("integer".equals(type) || "number".equals(type)) {
            return new com.google.gson.JsonPrimitive(0);
        }
        if ("boolean".equals(type)) {
            return new com.google.gson.JsonPrimitive(false);
        }
        if ("string".equals(type)) {
            String format = schema.has("format") ? schema.get("format").getAsString() : "";
            return switch (format) {
                case "uuid" -> new com.google.gson.JsonPrimitive(
                        "00000000-0000-0000-0000-000000000000");
                case "date" -> new com.google.gson.JsonPrimitive("2025-01-01");
                case "date-time" -> new com.google.gson.JsonPrimitive("2025-01-01T00:00:00Z");
                case "time" -> new com.google.gson.JsonPrimitive("00:00:00Z");
                default -> new com.google.gson.JsonPrimitive("");
            };
        }
        return new JsonObject();
    }

    private static String sampleType(JsonObject schema) {
        JsonElement type = schema.get("type");
        if (type == null || type.isJsonNull()) {
            return null;
        }
        if (type.isJsonPrimitive() && type.getAsJsonPrimitive().isString()) {
            return type.getAsString();
        }
        if (type.isJsonArray()) {
            for (JsonElement candidate : type.getAsJsonArray()) {
                if (candidate.isJsonPrimitive() && candidate.getAsJsonPrimitive().isString()
                        && !"null".equals(candidate.getAsString())) {
                    return candidate.getAsString();
                }
            }
        }
        return null;
    }

    private static JsonElement inferRecordsetPayload(String definition) {
        if (definition == null || definition.isBlank()) {
            return null;
        }

        Matcher matcher = RECORDSET_PATTERN.matcher(definition);
        if (!matcher.find()) {
            return null;
        }

        JsonObject payload = new JsonObject();
        String[] columns = matcher.group(1).split(",");
        for (String column : columns) {
            String[] parts = column.trim().split("\\s+", 2);
            if (parts.length == 0 || parts[0].isBlank()) {
                continue;
            }
            String columnName = unquoteIdentifier(parts[0]);
            payload.add(columnName, sampleValue(parts.length > 1 ? parts[1] : "text", columnName));
        }
        return payload;
    }

    private static String unquoteIdentifier(String identifier) {
        if (identifier.length() >= 2 && identifier.startsWith("\"") && identifier.endsWith("\"")) {
            return identifier.substring(1, identifier.length() - 1).replace("\"\"", "\"");
        }
        return identifier;
    }

    private static JsonElement inferFieldPayload(String definition) {
        if (definition == null || definition.isBlank()) {
            return null;
        }

        Set<String> fields = new LinkedHashSet<>();
        Matcher matcher = JSON_FIELD_PATTERN.matcher(definition);
        while (matcher.find()) {
            fields.add(matcher.group(1));
        }
        if (fields.isEmpty()) {
            return null;
        }

        JsonObject payload = new JsonObject();
        for (String field : fields) {
            if ("ids".equals(field)) {
                JsonArray ids = new JsonArray();
                ids.add("00000000-0000-0000-0000-000000000000");
                payload.add(field, ids);
                continue;
            }
            payload.addProperty(field, "");
        }
        return payload;
    }

    private static JsonElement sampleValue(String type, String columnName) {
        String normalizedType = type.toLowerCase();
        if (normalizedType.contains("uuid")) {
            return new com.google.gson.JsonPrimitive("00000000-0000-0000-0000-000000000000");
        }
        if (normalizedType.contains("bool")) {
            return new com.google.gson.JsonPrimitive(false);
        }
        if (normalizedType.contains("int") || normalizedType.contains("numeric") || normalizedType.contains("double") || normalizedType.contains("real")) {
            return new com.google.gson.JsonPrimitive(0);
        }
        if (normalizedType.contains("json")) {
            return new JsonObject();
        }
        if (normalizedType.contains("timestamp") || normalizedType.contains("date")) {
            return new com.google.gson.JsonPrimitive("2025-01-01T00:00:00Z");
        }
        if (columnName.toLowerCase().endsWith("_ids")) {
            JsonArray ids = new JsonArray();
            ids.add("00000000-0000-0000-0000-000000000000");
            return ids;
        }
        return new com.google.gson.JsonPrimitive("");
    }
}
