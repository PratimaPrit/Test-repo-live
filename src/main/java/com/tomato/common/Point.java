package com.tomato.common;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

/** A place in a request or an answer. */
public record Point(
        @NotNull @DecimalMin("-90") @DecimalMax("90") @Schema(example = "12.9716")
        Double lat,

        @NotNull @DecimalMin("-180") @DecimalMax("180") @Schema(example = "77.5946")
        Double lng) {}
