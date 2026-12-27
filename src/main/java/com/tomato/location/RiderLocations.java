package com.tomato.location;

import com.tomato.location.domain.LocationService;
import java.util.*;
import org.springframework.stereotype.Component;

/** What other modules may ask about where the riders are. */
@Component
public class RiderLocations {
    /** The Redis channel for new positions. */
    public static final String CHANNEL = "tracking.locations";

    private final LocationService locationService;

    public RiderLocations(LocationService locationService) {
        this.locationService = locationService;
    }

    /** Stores a position and tells the trackers. */
    public Map<String, Object> save(String riderId, boolean evaluation, Map<String, Object> body) {
        return locationService.save(riderId, evaluation, body);
    }

    /** The last known position of a rider. */
    public Map<String, Object> of(UUID riderId, boolean evaluation) {
        return locationService.position(riderId, evaluation);
    }

    /** Riders online within the radius, nearest first. */
    public List<Map<String, Object>> near(double lat, double lng, double radiusKm, boolean evaluation) {
        return locationService.near(lat, lng, radiusKm, evaluation);
    }

    /** Whether the rider is online. */
    public static boolean isFresh(Map<String, Object> position) {
        return LocationService.isFresh(position);
    }
}
