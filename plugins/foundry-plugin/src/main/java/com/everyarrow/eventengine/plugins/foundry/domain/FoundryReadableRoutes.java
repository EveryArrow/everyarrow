package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Generated HTTP routes consume the same table/action contract as request schemas. */
public final class FoundryReadableRoutes {
    private FoundryReadableRoutes() { }

    public static String segment(String name) {
        if (name == null) throw new IllegalArgumentException("A route name is required.");
        String normalized = name.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]+", "-")
                .replaceAll("-+", "-").replaceAll("^-|-$", "");
        if (normalized.isEmpty()) throw new IllegalArgumentException("A route name must contain letters or digits.");
        return normalized;
    }

    public static List<DbDiscoveredService> apply(String projectName, String surfaceName,
            List<DbDiscoveredService> endpoints, Map<String, JsonObject> schemas) {
        String prefix = "/" + segment(projectName) + "/" + segment(surfaceName);
        Map<String, String> tables = new HashMap<>();
        Set<String> routes = new HashSet<>();
        List<DbDiscoveredService> result = new ArrayList<>();
        for (DbDiscoveredService endpoint : endpoints) {
            JsonObject contract = schemas.get(FoundryRequestSchemaGenerator.key(endpoint.schema(), endpoint.function()));
            if (contract == null) throw new IllegalArgumentException("A generated request contract is required for readable routes.");
            String table = required(contract, "x-foundry-table");
            String base = prefix + "/" + segment(table);
            String identity = endpoint.schema() + "." + table;
            String previous = tables.putIfAbsent(base, identity);
            if (previous != null && !previous.equals(identity)) {
                throw new IllegalArgumentException("Selected tables produce the same route. Place them in different API surfaces.");
            }
            String route = base + suffix(contract);
            if (!routes.add(endpoint.httpMethod().toUpperCase(Locale.ROOT) + " " + route)) {
                throw new IllegalArgumentException("Selected actions produce the same HTTP method and route: " + route);
            }
            result.add(new DbDiscoveredService(endpoint.database(), endpoint.schema(), endpoint.function(),
                    endpoint.serviceType(), endpoint.httpMethod(), route, endpoint.description(),
                    endpoint.definition(), endpoint.jsonType(), endpoint.annotations()));
        }
        return List.copyOf(result);
    }

    private static String suffix(JsonObject contract) {
        return switch (required(contract, "x-foundry-operation")) {
            case "insert", "update", "delete", "hard_delete", "select_all" -> "";
            case "update_list" -> "/list";
            case "upsert" -> "/upsert";
            case "select_one" -> "/one";
            case "select_many" -> "/many";
            case "count" -> "/count";
            case "exists" -> "/exists";
            case "select_by_fk" -> "/by/" + relationship(contract, true);
            case "count_by_fk" -> "/count/by/" + relationship(contract, false);
            default -> throw new IllegalArgumentException("Unsupported generated route action.");
        };
    }

    private static String relationship(JsonObject contract, boolean filtered) {
        if (!contract.has("required") || !contract.get("required").isJsonArray()) {
            throw new IllegalArgumentException("Foreign-key routes require their complete key contract.");
        }
        List<String> fields = new ArrayList<>();
        contract.getAsJsonArray("required").forEach(field -> {
            String name = field.getAsString();
            if (filtered) {
                if (!name.startsWith("filter.")) throw new IllegalArgumentException("Invalid foreign-key filter contract.");
                name = name.substring("filter.".length());
            }
            fields.add(segment(name));
        });
        if (fields.isEmpty()) throw new IllegalArgumentException("Foreign-key routes require at least one key field.");
        return String.join("-", fields);
    }

    private static String required(JsonObject contract, String field) {
        if (!contract.has(field) || contract.get(field).isJsonNull()) {
            throw new IllegalArgumentException("Generated route contract is missing " + field);
        }
        return contract.get(field).getAsString();
    }
}
