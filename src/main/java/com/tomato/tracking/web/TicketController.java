package com.tomato.tracking.web;

import com.tomato.common.Json;
import com.tomato.common.security.Actor;
import com.tomato.tracking.domain.TrackingTicketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Live tracking")
class TicketController {
    private final TrackingTicketService ticketService;

    TicketController(TrackingTicketService ticketService) {
        this.ticketService = ticketService;
    }

    @Operation(
            summary = "Get a ticket for live tracking",
            description =
                    "Open /ws/tracking?ticket=<ticket> as a WebSocket within 60 seconds and send {\"type\":\"subscribe\",\"order_id\":\"<id>\"}. The server sends snapshot, status, rider_location and eta events, and a heartbeat every 15 seconds; answer it with {\"type\":\"pong\"}.")
    @ApiResponse(
            responseCode = "200",
            description = "The ticket",
            content = @Content(schema = @Schema(implementation = ApiSchemas.TrackingTicket.class)))
    @PostMapping("/api/tracking/tickets")
    ResponseEntity<Map<String, Object>> issue(
            @RequestBody @Schema(implementation = ApiSchemas.TicketRequest.class) Map<String, Object> body,
            HttpServletRequest request) {
        var ticket = ticketService.issue(Json.id(body, "order_id"), Actor.from(request));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ticket);
    }
}
