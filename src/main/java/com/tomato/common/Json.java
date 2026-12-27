package com.tomato.common;

import com.tomato.common.id.OrderId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.cfg.*;
import tools.jackson.databind.deser.jdk.StringDeserializer;
import tools.jackson.databind.exc.*;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.type.LogicalType;

/** Reads and writes JSON the same way for the API, the queue and the database. */
public final class Json {
    /** Refuses values of the wrong type instead of converting them. */
    public static final JsonMapper MAPPER = JsonMapper.builder()
            .findAndAddModules()
            .addModule(new SimpleModule().addDeserializer(String.class, new StorableText()))
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .withCoercionConfig(
                    LogicalType.Textual,
                    text -> text.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                            .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                            .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .withCoercionConfig(
                    LogicalType.Integer, number -> number.setCoercion(CoercionInputShape.Float, CoercionAction.Fail))
            .withCoercionConfig(
                    LogicalType.Boolean,
                    flag -> flag.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                            .setCoercion(CoercionInputShape.String, CoercionAction.Fail))
            .build();

    private Json() {}

    /** Refuses the null character, which PostgreSQL cannot store. */
    private static class StorableText extends StringDeserializer {
        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) {
            String text = super.deserialize(parser, context);
            if (text != null && text.indexOf('\0') >= 0)
                throw context.weirdStringException(text, String.class, "null character");
            return text;
        }
    }

    public static String write(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    public static <T> T read(String text, Class<T> type) {
        try {
            T value = MAPPER.readValue(text, type);
            if (value != null) return value;
        } catch (JacksonException e) {
            var refusal = refusal(e);
            if (refusal.isPresent()) throw refusal.get();
        }
        throw new ApiException(400, "INVALID_JSON", "Request body must be a JSON object.");
    }

    /** The error for a field that has the wrong type, if a field is at fault. */
    public static Optional<ApiException> refusal(Throwable error) {
        if (!(error instanceof DatabindException unreadable)) return Optional.empty();
        return unreadable.getPath().reversed().stream()
                .map(JacksonException.Reference::getPropertyName)
                .filter(Objects::nonNull)
                .findFirst()
                .flatMap(field -> switch (unreadable) {
                    case MismatchedInputException mismatch -> Optional.of(refusal(field, mismatch));
                    case ValueInstantiationException badId
                    when badId.getCause() instanceof IllegalArgumentException reason ->
                        Optional.of(ApiException.invalid(field, "INVALID_ID", field + " " + reason.getMessage() + "."));
                    default -> Optional.empty();
                });
    }

    private static ApiException refusal(String field, MismatchedInputException mismatch) {
        Class<?> type = mismatch.getTargetType() == null ? Object.class : mismatch.getTargetType();
        if (type == Instant.class)
            return ApiException.invalid(field, "INVALID_TIMESTAMP", "Invalid " + field + " timestamp.");
        if (type == BigDecimal.class)
            return ApiException.invalid(field, "INVALID_AMOUNT", field + " must be an amount in rupees.");
        return ApiException.invalid(field, "INVALID_INPUT", field + " " + expectation(type, mismatch) + ".");
    }

    private static String expectation(Class<?> type, MismatchedInputException mismatch) {
        if (type.getPackage() == OrderId.class.getPackage()) return "must be an ID";
        if (mismatch.getPath().getLast().getPropertyName() == null) return "must be a list of objects";
        if (type.isEnum()) return "must be one of " + MAPPER.convertValue(type.getEnumConstants(), List.class);
        if (type == String.class)
            return mismatch instanceof InvalidFormatException format && format.getValue() instanceof String
                    ? "contains a character that is not allowed"
                    : "must be a string";
        if (type == Integer.class || type == int.class) return "must be a whole number";
        if (type == Double.class || type == double.class) return "must be a number";
        if (type == Boolean.class) return "must be a boolean";
        if (Collection.class.isAssignableFrom(type)) return "must be a list";
        return "must be an object";
    }
}
