package com.tomato.tracking.web;

import com.tomato.common.Checks;
import com.tomato.common.security.Actor;
import com.tomato.tracking.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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
    @ApiResponse(responseCode = "200", description = "The ticket")
    @PostMapping("/api/tracking/tickets")
    ResponseEntity<TrackingTicket> issue(@RequestBody ApiSchemas.TicketRequest body, HttpServletRequest request) {
        var ticket = ticketService.issue(Checks.valid(body).order_id().uuid(), Actor.from(request));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ticket);
    }
}
