package com.tomato.common;

import jakarta.validation.*;
import java.util.Comparator;

/** Checks the rules written on a request record. */
public final class Checks {
    private static final Validator VALIDATOR =
            Validation.buildDefaultValidatorFactory().getValidator();

    private Checks() {}

    /** Returns the body, or names the field at fault. Call it after the role check, so that strangers get a 403. */
    public static <T> T valid(T body) {
        VALIDATOR.validate(body).stream()
                .min(Comparator.comparing(
                        violation -> violation.getPropertyPath().toString()))
                .ifPresent(violation -> {
                    String field = field(violation.getPropertyPath());
                    throw ApiException.invalid(field, "INVALID_INPUT", field + " " + violation.getMessage() + ".");
                });
        return body;
    }

    private static String field(Path path) {
        String field = null;
        for (var node : path) if (node.getKind() == ElementKind.PROPERTY) field = node.getName();
        return field;
    }
}
