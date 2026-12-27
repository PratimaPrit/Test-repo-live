package com.tomato.fulfillment;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.tomato.location.RiderPosition;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** An order with its rider, as they were at one moment. */
public record TrackedOrder(
        @JsonUnwrapped OrderView order,
        @Schema(nullable = true) RiderPosition rider,
        Instant as_of) {}
