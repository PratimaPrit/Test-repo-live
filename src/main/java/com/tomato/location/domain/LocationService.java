package com.tomato.location.domain;

import com.tomato.common.*;
import com.tomato.common.id.RiderId;
import com.tomato.location.*;
import java.time.*;
import java.util.*;
import org.slf4j.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Saves the riders' positions and finds riders nearby. */
@Service
public class LocationService {
    private static final Duration CLOCK_TOLERANCE = Duration.ofSeconds(30);
    private static final Logger log = LoggerFactory.getLogger(LocationService.class);
    private final PositionStore positions;

    LocationService(PositionStore positions) {
        this.positions = positions;
    }

    public PingReceived save(UUID riderId, boolean evaluation, Ping ping) {
        requirePossibleTime(Checks.valid(ping).recorded_at());
        var seen = positions
                .store(riderId, evaluation, ping)
                .orElseThrow(
                        () -> ApiException.conflict("STALE_LOCATION", "A newer location has already been received."));
        positions.announce(new RiderMoved(riderId));
        return new PingReceived(RiderId.of(riderId), seen, true);
    }

    /** Checks the time of the rider's device. */
    private static void requirePossibleTime(Instant recordedAt) {
        if (recordedAt == null) return;
        if (recordedAt.isAfter(Instant.now().plus(CLOCK_TOLERANCE)))
            throw ApiException.invalid("recorded_at", "INVALID_TIMESTAMP", "Location timestamp is in the future.");
        if (recordedAt.isBefore(Instant.EPOCH))
            throw ApiException.invalid("recorded_at", "INVALID_TIMESTAMP", "Invalid recorded_at timestamp.");
    }

    public RiderPosition position(UUID riderId, boolean evaluation) {
        return positions.read(riderId, evaluation);
    }

    public List<NearbyRider> near(double lat, double lng, double radiusKm, boolean evaluation) {
        return positions.near(lat, lng, radiusKm, evaluation).stream()
                .filter(rider -> rider.position().online())
                .toList();
    }

    /** Takes silent riders off the map. */
    @Scheduled(fixedDelay = 30_000)
    void removeSilentRiders() {
        try {
            positions.removeSilentSince(Instant.now().minus(RiderPosition.SILENCE_LIMIT));
        } catch (RuntimeException e) {
            log.warn("Location cleanup deferred: {}", e.getClass().getSimpleName());
        }
    }
}
