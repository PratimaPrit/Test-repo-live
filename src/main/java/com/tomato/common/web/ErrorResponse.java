package com.tomato.common.web;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.tomato.common.ApiException;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

/** The error format of the API. */
public record ErrorResponse(@Schema(requiredMode = REQUIRED) ErrorBody error) {
    public record ErrorBody(
            @Schema(requiredMode = REQUIRED, description = "Stable machine-readable code", example = "INVALID_INPUT")
            String code,

            @Schema(requiredMode = REQUIRED) String message,

            @Schema(
                    requiredMode = REQUIRED,
                    description = "field names the request field or header at fault, when there is one",
                    example = "{\"field\":\"restaurant_id\"}")
            Map<String, String> details,

            @Schema(requiredMode = REQUIRED) String request_id) {}

    public static ErrorResponse of(ApiException error, String requestId) {
        return new ErrorResponse(new ErrorBody(
                error.code,
                error.getMessage(),
                error.field == null ? Map.of() : Map.of("field", error.field),
                requestId));
    }

    public static ErrorResponse of(String code, String message, String requestId) {
        return new ErrorResponse(new ErrorBody(code, message, Map.of(), requestId));
    }
}
