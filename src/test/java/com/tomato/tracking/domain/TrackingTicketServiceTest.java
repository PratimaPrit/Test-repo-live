package com.tomato.tracking.domain;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.tomato.common.*;
import com.tomato.common.security.*;
import com.tomato.fulfillment.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.*;

class TrackingTicketServiceTest {
    final OrdersApi orders = mock(OrdersApi.class);
    final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    final TrackingTicketService service =
            new TrackingTicketService(orders, redis, new Tokens("actor-key-for-testing-at-least-32-characters"));
    final UUID order = UUID.randomUUID(), customer = UUID.randomUUID();

    @Test
    void aTicketWorksOnce() {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        var stored = new TrackingTicketService.Stored(
                customer,
                Role.CUSTOMER,
                true,
                order,
                Instant.now().plusSeconds(60).getEpochSecond());
        when(values.getAndDelete(TrackingTicketService.key("ticket"))).thenReturn(Json.write(stored), (String) null);
        when(orders.view(order)).thenReturn(TestViews.order(order, customer));
        assertEquals(order, service.consume("ticket").orderId());
        assertEquals("INVALID_TICKET", assertThrows(ApiException.class, () -> service.consume("ticket")).code);
    }

    @Test
    void anotherCustomersOrderGetsNoTicket() {
        when(orders.view(order)).thenReturn(TestViews.order(order, UUID.randomUUID()));
        assertThrows(ApiException.class, () -> service.issue(order, new Actor(customer, Role.CUSTOMER, true, null)));
        verifyNoInteractions(redis);
    }
}
