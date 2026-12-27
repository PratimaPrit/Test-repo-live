package com.tomato.location.web;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.*;

/** The JSON of this module, for the API docs. */
final class ApiSchemas {
    private ApiSchemas() {}

    record Ping(
            @Schema(requiredMode = REQUIRED, minimum = "-85.05112878", maximum = "85.05112878", example = "12.9716")
            double lat,

            @Schema(requiredMode = REQUIRED, minimum = "-180", maximum = "180", example = "77.5946")
            double lng,

            @Schema(
                    description = "Optional ordering: within a session, a ping with an older sequence is refused",
                    maxLength = 128)
            String session_id,

            Integer sequence,

            @Schema(description = "Optional device time; older pings are refused")
            Instant recorded_at) {}

    record PingReceived(UUID rider_id, Instant received_at, boolean online) {}
}
