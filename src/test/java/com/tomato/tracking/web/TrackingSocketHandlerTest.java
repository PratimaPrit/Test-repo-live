package com.tomato.tracking.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.tomato.common.Json;
import com.tomato.common.id.OrderId;
import com.tomato.common.security.*;
import com.tomato.fulfillment.*;
import com.tomato.tracking.domain.TrackingAccess;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.socket.*;
import tools.jackson.databind.JsonNode;

class TrackingSocketHandlerTest {
    final OrdersApi orders = mock(OrdersApi.class);
    final TrackingSocketHandler handler = new TrackingSocketHandler(orders);
    final WebSocketSession socket = mock(WebSocketSession.class);
    final BlockingQueue<JsonNode> sent = new LinkedBlockingQueue<>();
    final UUID order = UUID.randomUUID(), customer = UUID.randomUUID();

    @BeforeEach
    void connect() throws Exception {
        var access = new TrackingAccess(
                new Actor(customer, Role.CUSTOMER, true, null),
                order,
                Instant.now().plusSeconds(60).getEpochSecond());
        when(socket.getId()).thenReturn("socket");
        when(socket.isOpen()).thenReturn(true);
        when(socket.getAttributes()).thenReturn(Map.of(TrackingSocketHandler.ACCESS, access));
        doAnswer(call -> call.getArgument(0) instanceof TextMessage text
                                && sent.add(Json.MAPPER.readTree(text.getPayload()))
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

    void subscribe(UUID orderId) throws Exception {
        handler.handleTextMessage(
                socket, new TextMessage(Json.write(new TrackingMessages.FromClient("subscribe", OrderId.of(orderId)))));
    }

    JsonNode next() throws Exception {
        return Objects.requireNonNull(sent.poll(5, TimeUnit.SECONDS), "Nothing was sent");
    }

    @Test
    void aSubscriberGetsTheOrderAndItsEta() throws Exception {
        when(orders.tracking(order))
                .thenReturn(new TrackedOrder(TestViews.order(order, customer), null, Instant.now()));
        subscribe(order);
        handler.refresh();
        var snapshot = next();
        assertEquals("snapshot", snapshot.get("type").asString());
        assertEquals(OrderId.of(order).toString(), snapshot.at("/data/id").asString());
        var eta = next();
        assertEquals("eta", eta.get("type").asString());
        assertEquals(123, eta.at("/data/eta_seconds").asInt());
    }

    @Test
    void anOutageIsReportedWithoutClosingTheConnection() throws Exception {
        when(orders.tracking(order)).thenThrow(new DataAccessResourceFailureException("down"));
        subscribe(order);
        handler.refresh();
        assertEquals("error", next().get("type").asString());
        verify(socket, never()).close(any());
    }

    @Test
    void aTicketIsGoodForItsOwnOrderOnly() throws Exception {
        subscribe(UUID.randomUUID());
        verify(socket).close(CloseStatus.POLICY_VIOLATION);
    }
}
