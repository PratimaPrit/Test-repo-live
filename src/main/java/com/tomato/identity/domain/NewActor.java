package com.tomato.identity.domain;

import com.tomato.common.security.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

public record NewActor(
        @NotNull @Schema(allowableValues = {"restaurant", "rider"})
        Role role,

        @NotBlank String email,
        @NotBlank @Schema(minLength = 12, maxLength = 72) String password,
        String phone,

        @Min(1) @Max(10) @Schema(description = "Riders: orders carried at once", defaultValue = "2")
        Integer capacity,

        @DecimalMin("-85") @DecimalMax("85") @Schema(description = "Restaurants: required")
        Double lat,

        @DecimalMin("-180") @DecimalMax("180") @Schema(description = "Restaurants: required")
        Double lng) {
    public NewActor {
        if (capacity == null) capacity = 2;
    }
}
