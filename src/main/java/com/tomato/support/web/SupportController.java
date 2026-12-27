package com.tomato.support.web;

import com.tomato.common.Json;
import com.tomato.common.security.Actor;
import com.tomato.support.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Support")
class SupportController {
    private final SupportAnswerService answerService;
    private final TicketService ticketService;

    SupportController(SupportAnswerService answerService, TicketService ticketService) {
        this.answerService = answerService;
        this.ticketService = ticketService;
    }

    @Operation(summary = "Ask about an order: where it is, or why it is late")
    @ApiResponse(
            responseCode = "200",
            description = "An answer made of verified facts",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Answer.class)))
    @PostMapping("/api/support/ask")
    Map<String, Object> ask(
            @RequestBody @Schema(implementation = ApiSchemas.Question.class) Map<String, Object> body,
            HttpServletRequest request) {
        String orderId = body.get("order_id") == null ? null : Json.id(body, "order_id");
        return answerService.ask(orderId, Json.text(body, "question"), Actor.from(request));
    }

    @Operation(summary = "Open a customer-care ticket")
    @ApiResponse(
            responseCode = "200",
            description = "Ticket recorded",
            content = @Content(schema = @Schema(implementation = ApiSchemas.TicketOpened.class)))
    @PostMapping("/api/support/tickets")
    Map<String, Object> open(
            @RequestBody @Schema(implementation = ApiSchemas.NewTicket.class) Map<String, Object> body,
            HttpServletRequest request) {
        return ticketService.open(Json.id(body, "order_id"), Json.text(body, "message"), Actor.from(request));
    }

    @Operation(summary = "Read a ticket")
    @ApiResponse(
            responseCode = "200",
            description = "The ticket",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Ticket.class)))
    @GetMapping("/api/support/tickets/{id}")
    Map<String, Object> read(@PathVariable String id, HttpServletRequest request) {
        return ticketService.read(id, Actor.from(request));
    }

    @Operation(summary = "Latest 100 tickets")
    @ApiResponse(
            responseCode = "200",
            description = "The tickets",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Tickets.class)))
    @GetMapping("/api/admin/tickets")
    Map<String, Object> latest(HttpServletRequest request) {
        return ticketService.latest(Actor.from(request));
    }

    @Operation(summary = "Update a ticket")
    @ApiResponse(
            responseCode = "200",
            description = "The ticket",
            content = @Content(schema = @Schema(implementation = ApiSchemas.Ticket.class)))
    @PostMapping("/api/admin/tickets/{id}/status")
    Map<String, Object> update(
            @PathVariable String id,
            @RequestBody @Schema(implementation = ApiSchemas.TicketUpdate.class) Map<String, Object> body,
            HttpServletRequest request) {
        return ticketService.update(id, Json.text(body, "status"), Json.text(body, "note"), Actor.from(request));
    }
}
