package com.tomato.tracking.domain;

import io.swagger.v3.oas.annotations.media.Schema;

public record TrackingTicket(
        @Schema(description = "Single use") String ticket,
        @Schema(description = "Seconds", example = "60") long expires_in) {}
