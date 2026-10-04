package com.everyarrow.eventengine.core.routing;

import com.google.gson.*;
import java.util.List;
import com.everyarrow.eventengine.core.routing.ServiceCallFactory.InvalidQueryParameterException;

/** Converts query values explicitly declared by the registry contract. */
final class ContractQueryValue {
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();

    private ContractQueryValue() {}

    static JsonElement decode(List<String> values, JsonObject schema) throws InvalidQueryParameterException {
        String type = declaredType(schema);
        if ("array".equals(type)) {
            JsonArray result = new JsonArray();
            JsonObject items = schema.has("items") && schema.get("items").isJsonObject()
                    ? schema.getAsJsonObject("items") : null;
            if (values.size() == 1 && values.get(0).stripLeading().startsWith("[")) {
                try {
                    JsonElement parsed = JSON.fromJson(values.get(0), JsonElement.class);
                    if (parsed == null || !parsed.isJsonArray()) throw new InvalidQueryParameterException();
                    return parsed;
                } catch (JsonParseException ex) {
                    throw new InvalidQueryParameterException();
                }
            }
            for (String value : values) {
                result.add(decode(List.of(value), items));
            }
            return result;
        }
        if ("object".equals(type)) {
            if (values.size() != 1) throw new InvalidQueryParameterException();
            try {
                JsonElement parsed = JSON.fromJson(values.get(0), JsonElement.class);
                if (parsed == null || !parsed.isJsonObject()) throw new InvalidQueryParameterException();
                return parsed;
            } catch (JsonParseException ex) {
                throw new InvalidQueryParameterException();
            }
        }
        if (List.of("integer", "number", "boolean").contains(type)) {
            if (values.size() != 1) throw new InvalidQueryParameterException();
            try {
                JsonElement value = JSON.fromJson(values.get(0), JsonElement.class);
                if (value == null || !value.isJsonPrimitive()) throw new InvalidQueryParameterException();
                JsonPrimitive scalar = value.getAsJsonPrimitive();
                if ("boolean".equals(type)) {
                    if (!scalar.isBoolean()) throw new InvalidQueryParameterException();
                } else {
                    if (!scalar.isNumber()) throw new InvalidQueryParameterException();
                    if ("integer".equals(type) && scalar.getAsBigDecimal().stripTrailingZeros().scale() > 0) {
                        throw new InvalidQueryParameterException();
                    }
                }
                return scalar;
            } catch (JsonParseException | ArithmeticException | NumberFormatException ex) {
                throw new InvalidQueryParameterException();
            }
        }
        if (values.size() == 1) return new JsonPrimitive(values.get(0));
        JsonArray result = new JsonArray();
        values.forEach(result::add);
        return result;
    }

    private static String declaredType(JsonObject schema) {
        if (schema == null || !schema.has("type")) return "";
        JsonElement type = schema.get("type");
        if (type.isJsonPrimitive()) return type.getAsString();
        if (type.isJsonArray()) {
            String nonNull = "";
            for (JsonElement candidate : type.getAsJsonArray()) {
                if (!candidate.isJsonPrimitive()) return "";
                String name = candidate.getAsString();
                if ("null".equals(name)) continue;
                if (!nonNull.isEmpty()) return "";
                nonNull = name;
            }
            return nonNull;
        }
        return "";
    }

}
