package com.tomato.tracking.web;

import com.tomato.tracking.domain.TrackingAccess;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

/** One open tracking connection. */
class TrackingConnection {
    private static final int SEND_LIMIT_MILLIS = 5000;
    private static final int BUFFER_BYTES = 65536;
    final WebSocketSession socket;
    final TrackingAccess access;
    final AtomicBoolean busy = new AtomicBoolean();
    volatile boolean subscribed = false;
    volatile boolean dirty = true;
    volatile UUID riderId;
    volatile long version = -1;
    volatile long lastRefresh = 0;
    volatile long lastPong = System.currentTimeMillis();

    TrackingConnection(WebSocketSession session, TrackingAccess access) {
        this.socket = new ConcurrentWebSocketSessionDecorator(session, SEND_LIMIT_MILLIS, BUFFER_BYTES);
        this.access = access;
    }
}
