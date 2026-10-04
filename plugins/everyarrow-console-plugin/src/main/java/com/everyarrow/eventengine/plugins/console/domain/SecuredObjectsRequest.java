package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonObject;
import java.util.Set;
import java.util.UUID;

/** Bounded inspection input; no actor identity or permission mutation fields. */
public record SecuredObjectsRequest(String objectClass, String consoleId, String projectId,
                                    String search, String protection, int offset, int limit) {
    public static SecuredObjectsRequest parse(JsonObject request) {
        if (request == null) throw new IllegalArgumentException("Inventory request required");
        String kind = text(request, "objectClass", "console-zone-item");
        if (!Set.of("console-zone-item", "registered-event").contains(kind)) {
            throw new IllegalArgumentException("Unsupported object class");
        }
        String protection = text(request, "protection", "all");
        if (!Set.of("all", "public", "authenticated", "capability", "unresolved").contains(protection)) {
            throw new IllegalArgumentException("Unsupported protection filter");
        }
        String search = text(request, "search", "").trim();
        if (search.length() > 120 || search.indexOf('\0') >= 0) throw new IllegalArgumentException("Search is too long");
        return new SecuredObjectsRequest(kind, uuid(text(request, "console_id", null)),
                optionalUuid(text(request, "project_id", null)), search, protection,
                integer(request, "offset", 0, 0, 100000), integer(request, "limit", 25, 1, 50));
    }

    private static String optionalUuid(String value) { return value == null ? null : uuid(value); }
    static String uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            throw new IllegalArgumentException("A valid scope UUID is required");
        }
        return UUID.fromString(value).toString();
    }
    private static String text(JsonObject object, String name, String fallback) {
        if (!object.has(name) || object.get(name).isJsonNull()) return fallback;
        if (!object.get(name).isJsonPrimitive() || !object.getAsJsonPrimitive(name).isString()) {
            throw new IllegalArgumentException("Expected text for " + name);
        }
        return object.get(name).getAsString();
    }
    private static int integer(JsonObject object, String name, int fallback, int min, int max) {
        if (!object.has(name)) return fallback;
        if (!object.get(name).isJsonPrimitive() || !object.getAsJsonPrimitive(name).isNumber()
                || !object.get(name).toString().matches("[0-9]{1,6}")) throw new IllegalArgumentException("Invalid " + name);
        int value = object.get(name).getAsInt();
        if (value < min || value > max) throw new IllegalArgumentException("Invalid " + name);
        return value;
    }
}
