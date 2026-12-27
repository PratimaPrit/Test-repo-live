package com.tomato.fulfillment.domain;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.sun.net.httpserver.HttpServer;
import com.tomato.common.Geo;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.*;

class TrafficClientTest {
    static final List<Geo.Point> ROUTE = List.of(new Geo.Point(12.9352, 77.6245), new Geo.Point(.00001, 77.6408));
    final List<String> requests = new CopyOnWriteArrayList<>();
    final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    volatile int status = 200;
    volatile long delayMillis = 0;
    volatile String body = "{\"routes\":[{\"summary\":{\"lengthInMeters\":6193,\"travelTimeInSeconds\":1046}}]}";
    HttpServer server;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void start() throws Exception {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        var calls = new AtomicLong();
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenAnswer(call -> calls.incrementAndGet());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().toString());
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    TrafficClient client(String key, int dailyCalls) {
        return new TrafficClient("http://127.0.0.1:" + server.getAddress().getPort(), key, dailyCalls, redis);
    }

    @Test
    void readsTheDrivingTimeInCurrentTraffic() {
        assertEquals(OptionalLong.of(1046), client("key", 10).drivingSeconds(ROUTE));
        assertEquals(
                "/routing/1/calculateRoute/12.935200,77.624500:0.000010,77.640800/json?traffic=true&routeRepresentation=summaryOnly&key=key",
                requests.getFirst());
    }

    @Test
    void stopsAtTheDailyLimit() {
        var client = client("key", 1);
        assertTrue(client.drivingSeconds(ROUTE).isPresent());
        assertTrue(client.drivingSeconds(ROUTE).isEmpty());
        assertEquals(1, requests.size());
    }

    @Test
    void oneRefusedCallDoesNotStopTheNext() {
        for (int refusal : new int[] {400, 429}) {
            status = refusal;
            var client = client("key", 10);
            assertTrue(client.drivingSeconds(ROUTE).isEmpty());
            status = 200;
            assertTrue(client.drivingSeconds(ROUTE).isPresent(), "Right after " + refusal);
        }
    }

    @Test
    void restsAfterAFailure() {
        for (int failure : new int[] {401, 403, 500}) {
            status = failure;
            var client = client("key", 10);
            assertTrue(client.drivingSeconds(ROUTE).isEmpty());
            status = 200;
            assertTrue(client.drivingSeconds(ROUTE).isEmpty(), "Right after " + failure);
        }
    }

    @Test
    void anUnreadableAnswerIsAFailure() {
        for (String answer : List.of("{}", "not json")) {
            body = answer;
            assertTrue(client("key", 10).drivingSeconds(ROUTE).isEmpty());
        }
    }

    @Test
    void doesNotWaitLongForASlowAnswer() {
        delayMillis = 4000;
        var client = client("key", 10);
        assertTimeout(
                java.time.Duration.ofMillis(3500),
                () -> assertTrue(client.drivingSeconds(ROUTE).isEmpty()));
    }

    @Test
    void isOffWithoutAKey() {
        assertTrue(client("", 10).drivingSeconds(ROUTE).isEmpty());
        assertTrue(requests.isEmpty());
    }
}
