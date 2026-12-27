package com.tomato.tracking.web;

import com.tomato.common.*;
import com.tomato.common.web.ErrorHandler;
import com.tomato.tracking.domain.TrackingTicketService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.http.server.*;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

/** Lets a WebSocket open only with a valid ticket. */
@Component
class TicketHandshake implements HandshakeInterceptor {
    private final TrackingTicketService ticketService;

    TicketHandshake(TrackingTicketService ticketService) {
        this.ticketService = ticketService;
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler handler,
            Map<String, Object> attributes)
            throws IOException {
        String ticket = UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams()
                .getFirst("ticket");
        try {
            attributes.put(TrackingSocketHandler.ACCESS, ticketService.consume(ticket));
            return true;
        } catch (ApiException e) {
            response.setStatusCode(HttpStatus.valueOf(e.status));
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            var requestId =
                    ((ServletServerHttpRequest) request).getServletRequest().getAttribute("request_id");
            var error = ErrorHandler.body(e.code, e.getMessage(), Json.str(requestId));
            response.getBody().write(Json.write(error).getBytes(StandardCharsets.UTF_8));
            return false;
        }
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler, Exception exception) {}
}
