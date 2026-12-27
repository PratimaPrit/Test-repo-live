package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Asks TomTom how long a drive takes in current traffic. */
@Component
class TrafficClient {
    private static final Logger log = LoggerFactory.getLogger(TrafficClient.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(2);
    private static final Duration PAUSE = Duration.ofSeconds(30);
    private static final int NO_ROUTE = 400, TOO_MANY = 429;
    private final String base, key;
    private final int dailyCalls;
    private final StringRedisTemplate redis;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private volatile Instant pausedUntil = Instant.EPOCH;

    @Autowired
    TrafficClient(
            @Value("${TOMTOM_API_KEY:}") String key,
            @Value("${TOMTOM_DAILY_CALLS:2000}") int dailyCalls,
            StringRedisTemplate redis) {
        this("https://api.tomtom.com", key, dailyCalls, redis);
    }

    TrafficClient(String base, String key, int dailyCalls, StringRedisTemplate redis) {
        this.base = base;
        this.key = key;
        this.dailyCalls = dailyCalls;
        this.redis = redis;
    }

    /** Seconds of driving along the route, or empty if TomTom can't answer. */
    OptionalLong drivingSeconds(List<Geo.Point> route) {
        if (key.isBlank() || Instant.now().isBefore(pausedUntil)) return OptionalLong.empty();
        try {
            if (!takeCall()) return OptionalLong.empty();
            var request =
                    HttpRequest.newBuilder(address(route)).timeout(TIMEOUT).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == NO_ROUTE || response.statusCode() == TOO_MANY) return OptionalLong.empty();
            if (response.statusCode() != 200) return pause("HTTP " + response.statusCode());
            var seconds = Json.MAPPER.readTree(response.body()).at("/routes/0/summary/travelTimeInSeconds");
            return seconds.isIntegralNumber() ? OptionalLong.of(seconds.asLong()) : pause("no travel time");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return OptionalLong.empty();
        } catch (IOException | RuntimeException e) {
            return pause(e.getClass().getSimpleName());
        }
    }

    /** Counts a call. Returns false when the day's calls are used up. */
    private boolean takeCall() {
        String today = "traffic:calls:" + LocalDate.now(ZoneOffset.UTC);
        long calls = redis.opsForValue().increment(today);
        if (calls == 1) redis.expire(today, Duration.ofDays(2));
        return calls <= dailyCalls;
    }

    private URI address(List<Geo.Point> route) {
        String points = route.stream()
                .map(point -> String.format(Locale.ROOT, "%.6f,%.6f", point.lat(), point.lng()))
                .collect(Collectors.joining(":"));
        return URI.create(base + "/routing/1/calculateRoute/" + points
                + "/json?traffic=true&routeRepresentation=summaryOnly&key=" + key);
    }

    /** Stops asking for a while after a failure. */
    private OptionalLong pause(String reason) {
        pausedUntil = Instant.now().plus(PAUSE);
        log.warn("No live traffic for {} seconds: {}", PAUSE.toSeconds(), reason);
        return OptionalLong.empty();
    }
}
