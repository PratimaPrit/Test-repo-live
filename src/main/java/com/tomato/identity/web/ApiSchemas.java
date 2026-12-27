package com.tomato.identity.web;

import jakarta.validation.constraints.NotBlank;

/** The JSON of this module's smaller requests. */
final class ApiSchemas {
    private ApiSchemas() {}

    record Login(@NotBlank String email, @NotBlank String password) {}

    record RefreshToken(@NotBlank String refresh_token) {}
}
