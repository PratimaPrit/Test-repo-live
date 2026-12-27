package com.tomato.location;

import com.tomato.common.id.RiderId;
import java.time.Instant;
import java.util.UUID;

/** Rider positions set by the test. */
public class FakeLocations extends RiderLocations {
    public boolean online = true;
    public double lat, lng;

    public FakeLocations() {
        super(null);
    }

    @Override
    public RiderPosition of(UUID rider, boolean eval) {
        var seen = online ? Instant.now() : Instant.now().minus(RiderPosition.SILENCE_LIMIT);
        return RiderPosition.seen(RiderId.of(rider), lat, lng, seen);
    }
}
