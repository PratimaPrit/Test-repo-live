package com.tomato.location;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.Instant;

/** A position sent by a rider's phone. */
public record Ping(
        @NotNull @DecimalMin(LOWEST_LATITUDE) @DecimalMax(HIGHEST_LATITUDE) @Schema(example = "12.9716")
        Double lat,

        @NotNull @DecimalMin("-180") @DecimalMax("180") @Schema(example = "77.5946")
        Double lng,

        @Size(max = 128) @Schema(description = "Optional ordering: within a session, a ping with an older sequence is refused")
        String session_id,

        @Min(0) Integer sequence,

        @Schema(description = "Optional device time; older pings are refused")
        Instant recorded_at) {
    /** Redis GEO reaches no further north or south. */
    private static final String HIGHEST_LATITUDE = "85.05112878";

    private static final String LOWEST_LATITUDE = "-85.05112878";

    public static Ping at(double lat, double lng) {
        return new Ping(lat, lng, null, null, null);
    }
}
