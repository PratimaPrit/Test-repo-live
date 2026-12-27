package com.tomato.identity.domain;

import com.tomato.common.security.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(name = "Register")
public record NewCustomer(
        @NotBlank @Schema(example = "asha@example.com") String email,
        @NotBlank @Schema(minLength = 12, maxLength = 72) String password,
        @Schema(description = "10 to 16 digits") String phone,
        @Schema(hidden = true) Role role) {}
