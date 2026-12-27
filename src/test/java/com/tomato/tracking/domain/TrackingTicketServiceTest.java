package com.tomato.tracking.domain;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.tomato.common.*;
import com.tomato.common.security.*;
import com.tomato.fulfillment.OrdersApi;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.*;

class TrackingTicketServiceTest {
    final OrdersApi orders = mock(OrdersApi.class);
    final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    final TrackingTicketService service =
            new TrackingTicketService(orders, redis, new Tokens("actor-key-for-testing-at-least-32-characters"));
    final String order = UUID.randomUUID().toString();

    @Test
    void aTicketWorksOnce() {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        var stored = Json.map(
                "actor_id",
                "customer",
                "role",
                "customer",
                "evaluation",
                true,
                "order_id",
                order,
                "expires",
                Instant.now().plusSeconds(60).getEpochSecond());
        when(values.getAndDelete(TrackingTicketService.key("ticket"))).thenReturn(Json.write(stored), (String) null);
        when(orders.view(order)).thenReturn(Json.map("customer_id", "customer", "evaluation", true));
        assertEquals(order, service.consume("ticket").orderId());
        assertEquals("INVALID_TICKET", assertThrows(ApiException.class, () -> service.consume("ticket")).code);
    }

    @Test
    void anotherCustomersOrderGetsNoTicket() {
        when(orders.view(order)).thenReturn(Json.map("customer_id", "other", "evaluation", true));
        assertThrows(ApiException.class, () -> service.issue(order, new Actor("customer", "customer", true, null)));
        verifyNoInteractions(redis);
    }
}
