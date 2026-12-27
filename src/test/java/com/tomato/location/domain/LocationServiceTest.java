package com.tomato.location.domain;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.tomato.common.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

class LocationServiceTest {
    final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    final LocationService service = new LocationService(new PositionStore(redis));

    void refuses(String field, Map<String, Object> ping) {
        var error = assertThrows(
                ApiException.class, () -> service.save(UUID.randomUUID().toString(), true, ping));
        assertEquals(400, error.status);
        assertEquals(field, error.field);
        verifyNoInteractions(redis);
    }

    @Test
    void badPingsAreRefusedBeforeAnythingIsStored() {
        refuses("lat", Json.map("lat", 86, "lng", 77.5));
        refuses("session_id", Json.map("lat", 12.9, "lng", 77.5, "session_id", null));
        refuses("recorded_at", Json.map("lat", 12.9, "lng", 77.5, "recorded_at", "yesterday"));
        refuses("recorded_at", Json.map("lat", 12.9, "lng", 77.5, "recorded_at", "2999-01-01T00:00:00Z"));
        refuses("recorded_at", Json.map("lat", 12.9, "lng", 77.5, "recorded_at", "+999999999-12-31T00:00:00Z"));
    }
}
