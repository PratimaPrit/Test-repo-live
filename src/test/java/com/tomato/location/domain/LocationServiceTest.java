package com.tomato.location.domain;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.tomato.common.*;
import com.tomato.location.Ping;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

class LocationServiceTest {
    final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    final LocationService service = new LocationService(new PositionStore(redis));

    void refuses(String field, Ping ping) {
        var error = assertThrows(ApiException.class, () -> service.save(UUID.randomUUID(), true, ping));
        assertEquals(400, error.status);
        assertEquals(field, error.field);
        verifyNoInteractions(redis);
    }

    static Ping recorded(String time) {
        return new Ping(12.9, 77.5, null, null, Instant.parse(time));
    }

    @Test
    void badPingsAreRefusedBeforeAnythingIsStored() {
        refuses("lat", Ping.at(86, 77.5));
        refuses("lat", new Ping(null, 77.5, null, null, null));
        refuses("lng", Ping.at(12.9, Double.NaN));
        refuses("session_id", new Ping(12.9, 77.5, "s".repeat(129), 1, null));
        refuses("sequence", new Ping(12.9, 77.5, "s", -1, null));
        refuses("recorded_at", recorded("2999-01-01T00:00:00Z"));
        refuses("recorded_at", recorded("+999999999-12-31T00:00:00Z"));
        refuses("recorded_at", recorded("-999999999-01-01T00:00:00Z"));
    }
}
