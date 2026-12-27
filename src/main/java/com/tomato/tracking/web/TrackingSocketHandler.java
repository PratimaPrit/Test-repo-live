package com.tomato.tracking.web;

import com.tomato.common.*;
import com.tomato.fulfillment.OrdersApi;
import com.tomato.tracking.domain.TrackingAccess;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/** Sends order updates to the tracking connections. */
@Component
class TrackingSocketHandler extends TextWebSocketHandler {
    static final String ACCESS = "access";
    private static final long SILENCE_LIMIT_MILLIS = 45_000;
    private static final long SAFETY_REFRESH_MILLIS = 30_000;
    private static final int PARALLEL_REFRESHES = 20;
    private final OrdersApi orders;
    private final Map<String, TrackingConnection> connections = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore permits = new Semaphore(PARALLEL_REFRESHES);

    TrackingSocketHandler(OrdersApi orders) {
        this.orders = orders;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(2048);
        connections.put(session.getId(), new TrackingConnection(session, (TrackingAccess)
                session.getAttributes().get(ACCESS)));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        var connection = connections.get(session.getId());
        if (connection == null) return;
        try {
            var body = Json.read(message.getPayload());
            if ("pong".equals(body.get("type"))) {
                connection.lastPong = System.currentTimeMillis();
                return;
            }
            boolean own = "subscribe".equals(body.get("type"))
                    && connection.access.orderId().equals(body.get("order_id"));
            ApiException.require(own, 403, "FORBIDDEN", "Ticket is bound to one order.");
            connection.dirty = true;
            connection.subscribed = true;
        } catch (ApiException e) {
            session.close(CloseStatus.POLICY_VIOLATION);
        }
    }

    @Override
    protected void handlePongMessage(WebSocketSession session, PongMessage message) {
        var connection = connections.get(session.getId());
        if (connection != null) connection.lastPong = System.currentTimeMillis();
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        connections.remove(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable error) throws IOException {
        connections.remove(session.getId());
        session.close(CloseStatus.SERVER_ERROR);
    }

    void orderChanged(String orderId) {
        markDirty(connection -> orderId.equals(connection.access.orderId()));
    }

    void riderMoved(String riderId) {
        markDirty(connection -> riderId.equals(connection.riderId));
    }

    private void markDirty(Predicate<TrackingConnection> concerned) {
        connections.values().stream().filter(concerned).forEach(connection -> connection.dirty = true);
    }

    @Scheduled(fixedDelay = 250)
    void refresh() {
        long now = System.currentTimeMillis();
        for (var connection : connections.values()) {
            if (connection.access.expiresAt() <= now / 1000 || now - connection.lastPong > SILENCE_LIMIT_MILLIS)
                close(connection, CloseStatus.POLICY_VIOLATION);
            else if (connection.subscribed
                    && (connection.dirty || now - connection.lastRefresh >= SAFETY_REFRESH_MILLIS)) refresh(connection);
        }
    }

    private void refresh(TrackingConnection connection) {
        if (!connection.busy.compareAndSet(false, true)) return;
        if (!permits.tryAcquire()) {
            connection.busy.set(false);
            return;
        }
        connection.dirty = false;
        executor.submit(() -> {
            try {
                push(connection);
            } finally {
                connection.busy.set(false);
                permits.release();
            }
        });
    }

    private void push(TrackingConnection connection) {
        try {
            Map<String, Object> order;
            connection.lastRefresh = System.currentTimeMillis();
            try {
                order = orders.tracking(connection.access.orderId());
            } catch (DataAccessException | TransactionException e) {
                send(connection, "error", Json.map("code", "SNAPSHOT_UNAVAILABLE", "retryable", true));
                return;
            }
            connection.access.actor().order(order);
            long version = (long) order.get("version");
            if (version < connection.version) return;
            String type =
                    connection.version < 0 ? "snapshot" : version > connection.version ? "status" : "rider_location";
            connection.version = version;
            connection.riderId = Json.str(order.get("rider_id"));
            send(connection, type, order);
            send(
                    connection,
                    "eta",
                    Json.map(
                            "eta_seconds",
                            order.get("eta_seconds"),
                            "eta_method",
                            order.get("eta_method"),
                            "as_of",
                            order.get("as_of")));
        } catch (ApiException e) {
            close(connection, CloseStatus.POLICY_VIOLATION);
        } catch (IOException | RuntimeException e) {
            close(connection, CloseStatus.SERVER_ERROR);
        }
    }

    @Scheduled(fixedDelay = 15000)
    void heartbeat() {
        for (var connection : connections.values()) {
            try {
                connection.socket.sendMessage(new PingMessage());
                send(
                        connection,
                        "heartbeat",
                        Json.map("server_time", Instant.now().toString()));
            } catch (IOException | RuntimeException e) {
                close(connection, CloseStatus.SERVER_ERROR);
            }
        }
    }

    private static void send(TrackingConnection connection, String type, Object data) throws IOException {
        var event = Json.map(
                "event_id", UUID.randomUUID().toString(),
                "type", type,
                "order_id", connection.access.orderId(),
                "occurred_at", Instant.now().toString(),
                "order_version", Math.max(0, connection.version),
                "data", data);
        connection.socket.sendMessage(new TextMessage(Json.write(event)));
    }

    private void close(TrackingConnection connection, CloseStatus status) {
        connections.remove(connection.socket.getId());
        try {
            connection.socket.close(status);
        } catch (IOException ignored) {
        }
    }

    @PreDestroy
    void shutdown() {
        executor.close();
    }
}
