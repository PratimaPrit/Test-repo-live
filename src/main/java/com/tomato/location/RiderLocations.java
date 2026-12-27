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
    public void save(UUID riderId, boolean evaluation, Ping ping) {
        locationService.save(riderId, evaluation, ping);
    }

    /** The last known position of a rider. */
    public RiderPosition of(UUID riderId, boolean evaluation) {
        return locationService.position(riderId, evaluation);
    }

    /** Riders online within the radius, nearest first. */
    public List<NearbyRider> near(double lat, double lng, double radiusKm, boolean evaluation) {
        return locationService.near(lat, lng, radiusKm, evaluation);
    }
}
