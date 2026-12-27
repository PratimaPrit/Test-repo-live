package com.tomato.identity.domain;

import com.tomato.common.id.AccountId;
import com.tomato.common.security.Role;
import io.swagger.v3.oas.annotations.media.Schema;

/** The answer to someone who signed in. */
public record Credentials(
        @Schema(description = "Bearer token for every other endpoint")
        String access_token,

        String refresh_token,

        @Schema(description = "Seconds", example = "900") int expires_in,

        AccountId id,
        Role role) {}
