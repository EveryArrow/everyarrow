package com.everyarrow.installation;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.StringReader;
import java.time.Instant;
import java.util.HashSet;

/** Strict protocol JSON: no duplicate names, coercions, trailing data or unbounded nesting. */
final class TokenJson {
    private TokenJson() { }
    static JsonObject object(String value) {
        if (value == null || value.length() > 65536) throw new AuthorizationException("INVALID_JSON");
        try (JsonReader reader = new JsonReader(new StringReader(value))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement parsed = read(reader, 0);
            if (!parsed.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException();
            return parsed.getAsJsonObject();
        } catch (Exception ex) { throw new AuthorizationException("INVALID_JSON"); }
    }
    private static JsonElement read(JsonReader r, int depth) throws java.io.IOException {
        if (depth > 16) throw new IllegalArgumentException();
        return switch (r.peek()) {
            case BEGIN_OBJECT -> {
                JsonObject o = new JsonObject(); var names = new HashSet<String>(); r.beginObject();
                while (r.hasNext()) { String name = r.nextName(); if (!names.add(name)) throw new IllegalArgumentException(); o.add(name, read(r, depth + 1)); }
                r.endObject(); yield o;
            }
            case BEGIN_ARRAY -> {
                JsonArray a = new JsonArray(); r.beginArray();
                while (r.hasNext()) { if (a.size() >= 64) throw new IllegalArgumentException(); a.add(read(r, depth + 1)); }
                r.endArray(); yield a;
            }
            case STRING -> new JsonPrimitive(r.nextString());
            case NUMBER -> new JsonPrimitive(new java.math.BigDecimal(r.nextString()));
            case BOOLEAN -> new JsonPrimitive(r.nextBoolean());
            case NULL -> { r.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw new IllegalArgumentException();
        };
    }
    static String text(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()
                || e.getAsString().isBlank() || e.getAsString().length() > (key.equals("token") || key.equals("authorizationToken") ? 60000 : key.equals("accessToken") ? 16384 : 4096)) throw new AuthorizationException("INVALID_" + key);
        return e.getAsString();
    }
    static long number(JsonObject o, String key) {
        try {
            JsonElement e = o.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException();
            return e.getAsBigDecimal().longValueExact();
        } catch (Exception ex) { throw new AuthorizationException("INVALID_" + key); }
    }
    static Instant instant(JsonObject o, String key) {
        try { return Instant.parse(text(o, key)); }
        catch (Exception ex) { throw new AuthorizationException("INVALID_" + key); }
    }
}
