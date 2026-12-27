package com.tomato.common;

import java.util.*;
import tools.jackson.databind.json.JsonMapper;

public final class Json {
    public static final JsonMapper MAPPER =
            JsonMapper.builder().findAndAddModules().build();

    private Json() {}

    public static String write(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    public static Map<String, Object> read(String text) {
        Map<String, Object> body;
        try {
            body = object(MAPPER.readValue(text, Map.class));
        } catch (Exception e) {
            throw new ApiException(400, "INVALID_JSON", "Request body must be a JSON object.");
        }
        return checked(body);
    }

    /** Refuses infinite numbers and null characters. */
    public static Map<String, Object> checked(Map<String, Object> body) {
        body.forEach(Json::check);
        return body;
    }

    private static void check(String field, Object value) {
        switch (value) {
            case Double number
            when !Double.isFinite(number) ->
                throw ApiException.invalid(field, "INVALID_INPUT", field + " is too large.");
            case String text
            when text.indexOf('\0') >= 0 ->
                throw ApiException.invalid(
                        field, "INVALID_INPUT", field + " contains a character that is not allowed.");
            case Map<?, ?> map -> map.forEach((key, entry) -> check(key.toString(), entry));
            case List<?> list -> list.forEach(entry -> check(field, entry));
            case null, default -> {}
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Object value) {
        if (!(value instanceof Map<?, ?>)) throw new ApiException(400, "INVALID_INPUT", "Expected an object.");
        return (Map<String, Object>) value;
    }

    public static Map<String, Object> object(Map<String, Object> map, String key) {
        if (!(map.get(key) instanceof Map<?, ?> value))
            throw ApiException.invalid(key, "INVALID_INPUT", key + " must be an object.");
        return object(value);
    }

    public static Map<String, Object> map(Object... pairs) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }

    public static String text(Map<String, Object> map, String key) {
        Object v = map.get(key);
        if (!(v instanceof String s) || s.isBlank())
            throw ApiException.invalid(key, "INVALID_INPUT", key + " is required.");
        return s;
    }

    public static String optionalText(Map<String, Object> body, String key, String fallback, int max) {
        if (!body.containsKey(key)) return fallback;
        Object value = body.get(key);
        if (!(value instanceof String text))
            throw ApiException.invalid(key, "INVALID_INPUT", key + " must be a string.");
        if (text.length() > max)
            throw ApiException.invalid(key, "INVALID_INPUT", key + " must be at most " + max + " characters.");
        return text;
    }

    /** An optional text field that may also be null. */
    public static String nullableText(Map<String, Object> body, String key, int max) {
        return body.get(key) == null ? null : optionalText(body, key, null, max);
    }

    public static boolean bool(Map<String, Object> body, String key, boolean fallback) {
        if (!body.containsKey(key)) return fallback;
        Object value = body.get(key);
        if (!(value instanceof Boolean flag))
            throw ApiException.invalid(key, "INVALID_INPUT", key + " must be a boolean.");
        return flag;
    }

    public static String str(Object value) {
        return value == null ? null : value.toString();
    }

    public static UUID id(String value) {
        try {
            return UUID.fromString(value);
        } catch (Exception e) {
            throw new ApiException(400, "INVALID_ID", "Invalid identifier.");
        }
    }

    /** A required field holding an identifier. */
    public static String id(Map<String, Object> map, String key) {
        String value = text(map, key);
        try {
            UUID.fromString(value);
            return value;
        } catch (Exception e) {
            throw ApiException.invalid(key, "INVALID_ID", key + " must be a UUID.");
        }
    }

    public static int integer(Map<String, Object> body, String key, int defaultValue, int min, int max) {
        Object value = body.get(key);
        if (value == null) return defaultValue;
        try {
            int n = new java.math.BigDecimal(value.toString()).intValueExact();
            if (n < min || n > max) throw new ArithmeticException();
            return n;
        } catch (Exception e) {
            throw ApiException.invalid(
                    key, "INVALID_INPUT", key + " must be a whole number from " + min + " to " + max + ".");
        }
    }

    public static double number(Map<String, Object> body, String key, double min, double max) {
        try {
            double n = new java.math.BigDecimal(body.get(key).toString()).doubleValue();
            if (!Double.isFinite(n) || n < min || n > max) throw new ArithmeticException();
            return n;
        } catch (Exception e) {
            throw ApiException.invalid(
                    key, "INVALID_INPUT", key + " must be a number from " + min + " to " + max + ".");
        }
    }
}
