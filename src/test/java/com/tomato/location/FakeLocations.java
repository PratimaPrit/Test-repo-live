package com.tomato.location;

import com.tomato.common.Json;
import java.time.Instant;
import java.util.*;

/** Rider positions set by the test. */
public class FakeLocations extends RiderLocations {
    public boolean online = true;
    public double lat, lng;

    public FakeLocations() {
        super(null);
    }

    @Override
    public Map<String, Object> of(UUID rider, boolean eval) {
        return Json.map(
                "rider_id",
                rider.toString(),
                "online",
                online,
                "stale",
                !online,
                "observed_at",
                Instant.now().toString(),
                "lat",
                lat,
                "lng",
                lng);
    }
}
