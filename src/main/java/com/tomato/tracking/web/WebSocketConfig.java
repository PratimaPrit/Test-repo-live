package com.tomato.tracking.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.*;

@Configuration
@EnableWebSocket
class WebSocketConfig implements WebSocketConfigurer {
    private final TrackingSocketHandler handler;
    private final TicketHandshake handshake;
    private final String[] allowedOrigins;

    WebSocketConfig(
            TrackingSocketHandler handler,
            TicketHandshake handshake,
            @Value("${ALLOWED_ORIGINS:http://localhost:8080}") String[] allowedOrigins) {
        this.handler = handler;
        this.handshake = handshake;
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/tracking").addInterceptors(handshake).setAllowedOrigins(allowedOrigins);
    }
}
