package com.tomato.location.domain;

import com.tomato.common.*;
import java.time.*;
import java.util.*;
import org.slf4j.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Saves the riders' positions and finds riders nearby. */
@Service
public class LocationService {
    static final Duration SILENCE_LIMIT = Duration.ofSeconds(60);
    private static final double HIGHEST_LATITUDE = 85.05112878;
    private static final Logger log = LoggerFactory.getLogger(LocationService.class);
    private final PositionStore positions;

    LocationService(PositionStore positions) {
        this.positions = positions;
    }

    public Map<String, Object> save(String riderId, boolean evaluation, Map<String, Object> body) {
        Json.id(riderId);
        double lat = Json.number(body, "lat", -HIGHEST_LATITUDE, HIGHEST_LATITUDE);
        double lng = Json.number(body, "lng", -180, 180);
        String recordedAt = recordedAt(body);
        String session = Json.optionalText(body, "session_id", "", 128);
        int sequence = session.isEmpty() ? 0 : Json.integer(body, "sequence", 0, 0, Integer.MAX_VALUE);
        long seen = positions.store(riderId, evaluation, lat, lng, recordedAt, session, sequence);
        ApiException.require(seen > 0, 409, "STALE_LOCATION", "A newer location has already been received.");
        String observedAt = Instant.ofEpochMilli(seen).toString();
        positions.announce(Json.map(
                "rider_id", riderId, "lat", lat, "lng", lng, "observed_at", observedAt, "evaluation", evaluation));
        return Json.map("rider_id", riderId, "received_at", observedAt, "online", true);
    }

    /** Reads the time of the rider's device. */
    private static String recordedAt(Map<String, Object> body) {
        if (body.get("recorded_at") == null) return "";
        long time;
        try {
            time = Instant.parse(body.get("recorded_at").toString()).toEpochMilli();
        } catch (DateTimeException | ArithmeticException e) {
            throw ApiException.invalid("recorded_at", "INVALID_TIMESTAMP", "Invalid recorded_at timestamp.");
        }
        if (time > System.currentTimeMillis() + 30_000)
            throw ApiException.invalid("recorded_at", "INVALID_TIMESTAMP", "Location timestamp is in the future.");
        return Long.toString(time);
    }

    public Map<String, Object> position(UUID riderId, boolean evaluation) {
        return describe(riderId.toString(), positions.read(riderId.toString(), evaluation));
    }

    public List<Map<String, Object>> near(double lat, double lng, double radiusKm, boolean evaluation) {
        var riders = new ArrayList<Map<String, Object>>();
        for (var found : positions.near(lat, lng, radiusKm, evaluation)) {
            var rider = describe(found.riderId(), found.position());
            if (!Boolean.TRUE.equals(rider.get("online"))) continue;
            rider.put("distance_km", found.distanceKm());
            riders.add(rider);
        }
        return riders;
    }

    public static boolean isFresh(Map<String, Object> position) {
        return Boolean.TRUE.equals(position.get("online"))
                && Instant.parse((String) position.get("observed_at"))
                        .isAfter(Instant.now().minus(SILENCE_LIMIT));
    }

    private static Map<String, Object> describe(String riderId, Map<String, String> stored) {
        if (stored.isEmpty()) return Json.map("rider_id", riderId, "online", false, "stale", true);
        long seen = Long.parseLong(stored.get("seen"));
        boolean online = System.currentTimeMillis() - seen < SILENCE_LIMIT.toMillis();
        return Json.map(
                "rider_id",
                riderId,
                "lat",
                Double.parseDouble(stored.get("lat")),
                "lng",
                Double.parseDouble(stored.get("lng")),
                "observed_at",
                Instant.ofEpochMilli(seen).toString(),
                "online",
                online,
                "stale",
                !online);
    }

    /** Takes silent riders off the map. */
    @Scheduled(fixedDelay = 30_000)
    void removeSilentRiders() {
        try {
            positions.removeSilentSince(System.currentTimeMillis() - SILENCE_LIMIT.toMillis());
        } catch (RuntimeException e) {
            log.warn("Location cleanup deferred: {}", e.getClass().getSimpleName());
        }
    }
}
