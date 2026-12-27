package com.tomato.identity.domain;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

@Schema(name = "EvalRequest")
public record TestActorsRequest(
        @Min(0) @Max(1000) @Schema(example = "100") Integer riders,
        @Min(0) @Max(1000) @Schema(example = "5") Integer restaurants,
        @Min(0) @Max(1000) @Schema(example = "50") Integer customers,
        @NotNull @Valid Center near,

        @Min(1) @Max(10) @Schema(defaultValue = "2", example = "2")
        Integer rider_capacity) {
    /** Leaves room for the actors to stand around it. */
    public record Center(
            @NotNull @DecimalMin("-84.9") @DecimalMax("84.9") @Schema(example = "12.9716")
            Double lat,

            @NotNull @DecimalMin("-179") @DecimalMax("179") @Schema(example = "77.5946")
            Double lng) {}

    public TestActorsRequest {
        if (riders == null) riders = 0;
        if (restaurants == null) restaurants = 0;
        if (customers == null) customers = 0;
        if (rider_capacity == null) rider_capacity = 2;
    }
}
