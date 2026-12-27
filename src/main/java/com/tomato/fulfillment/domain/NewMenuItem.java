package com.tomato.fulfillment.domain;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record NewMenuItem(
        @NotBlank @Size(max = 200) String name,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "125.00")
        BigDecimal price) {}
