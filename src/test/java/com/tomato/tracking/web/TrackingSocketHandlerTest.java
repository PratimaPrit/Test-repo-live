package com.tomato.tracking.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.tomato.common.Json;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.OrdersApi;
import com.tomato.tracking.domain.TrackingAccess;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.socket.*;

class TrackingSocketHandlerTest {
    final OrdersApi orders = mock(OrdersApi.class);
    final TrackingSocketHandler handler = new TrackingSocketHandler(orders);
    final WebSocketSession socket = mock(WebSocketSession.class);
    final BlockingQueue<Map<String, Object>> sent = new LinkedBlockingQueue<>();
    final String order = UUID.randomUUID().toString();

    @BeforeEach
    void connect() throws Exception {
        var access = new TrackingAccess(
                new Actor("customer", "customer", true, null),
                order,
                Instant.now().plusSeconds(60).getEpochSecond());
        when(socket.getId()).thenReturn("socket");
        when(socket.isOpen()).thenReturn(true);
        when(socket.getAttributes()).thenReturn(Map.of(TrackingSocketHandler.ACCESS, access));
        doAnswer(call -> call.getArgument(0) instanceof TextMessage text && sent.add(Json.read(text.getPayload()))
                        ? null
                        : null)
                .when(socket)
                .sendMessage(any());
        handler.afterConnectionEstablished(socket);
    }

    @AfterEach
    void shutdown() {
        handler.shutdown();
    }

    void subscribe(String orderId) throws Exception {
        handler.handleTextMessage(
                socket, new TextMessage(Json.write(Json.map("type", "subscribe", "order_id", orderId))));
    }

    Map<String, Object> next() throws Exception {
        return Objects.requireNonNull(sent.poll(5, TimeUnit.SECONDS), "Nothing was sent");
    }

    @Test
    void aSubscriberGetsTheOrderAndItsEta() throws Exception {
        when(orders.tracking(order))
                .thenReturn(Json.map(
                        "customer_id",
                        "customer",
                        "evaluation",
                        true,
                        "status",
                        "READY",
                        "version",
                        1L,
                        "rider_id",
                        "rider",
                        "eta_seconds",
                        123L,
                        "eta_method",
                        "DISTANCE_ESTIMATE"));
        subscribe(order);
        handler.refresh();
        assertEquals("snapshot", next().get("type"));
        var eta = next();
        assertEquals("eta", eta.get("type"));
        assertEquals(123, Json.object(eta.get("data")).get("eta_seconds"));
    }

    @Test
    void anOutageIsReportedWithoutClosingTheConnection() throws Exception {
        when(orders.tracking(order)).thenThrow(new DataAccessResourceFailureException("down"));
        subscribe(order);
        handler.refresh();
        assertEquals("error", next().get("type"));
        verify(socket, never()).close(any());
    }

    @Test
    void aTicketIsGoodForItsOwnOrderOnly() throws Exception {
        subscribe(UUID.randomUUID().toString());
        verify(socket).close(CloseStatus.POLICY_VIOLATION);
    }
}
