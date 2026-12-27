package com.tomato.location;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tomato.common.id.RiderId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.*;

/** Where a rider was last seen. A rider who never sent a position has no place. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RiderPosition(
        RiderId rider_id,
        Double lat,
        Double lng,
        Instant observed_at,

        @Schema(description = "False after 60 seconds without a ping")
        boolean online,

        boolean stale) {
    /** After this long without a ping, a rider is offline. */
    public static final Duration SILENCE_LIMIT = Duration.ofSeconds(60);

    public static RiderPosition unknown(RiderId rider) {
        return new RiderPosition(rider, null, null, null, false, true);
    }

    public static RiderPosition seen(RiderId rider, double lat, double lng, Instant at) {
        boolean online = at.isAfter(Instant.now().minus(SILENCE_LIMIT));
        return new RiderPosition(rider, lat, lng, at, online, !online);
    }

    public boolean known() {
        return lat != null;
    }

    /** Whether the rider is still online, however long ago this position was read. */
    public boolean fresh() {
        return online && observed_at.isAfter(Instant.now().minus(SILENCE_LIMIT));
    }
}
