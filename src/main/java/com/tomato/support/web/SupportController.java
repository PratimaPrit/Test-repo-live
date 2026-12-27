package com.tomato.support.web;

import com.tomato.common.Checks;
import com.tomato.common.id.TicketId;
import com.tomato.common.security.Actor;
import com.tomato.support.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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
    @ApiResponse(responseCode = "200", description = "An answer made of verified facts")
    @PostMapping("/api/support/ask")
    Answer ask(@RequestBody ApiSchemas.Question body, HttpServletRequest request) {
        Checks.valid(body);
        return answerService.ask(body.order_id(), body.question(), Actor.from(request));
    }

    @Operation(summary = "Open a customer-care ticket")
    @ApiResponse(responseCode = "200", description = "Ticket recorded")
    @PostMapping("/api/support/tickets")
    TicketOpened open(@RequestBody ApiSchemas.NewTicket body, HttpServletRequest request) {
        Checks.valid(body);
        return ticketService.open(body.order_id(), body.message(), Actor.from(request));
    }

    @Operation(summary = "Read a ticket")
    @ApiResponse(responseCode = "200", description = "The ticket")
    @GetMapping("/api/support/tickets/{id}")
    TicketView read(@PathVariable TicketId id, HttpServletRequest request) {
        return ticketService.read(id.uuid(), Actor.from(request));
    }

    @Operation(summary = "Latest 100 tickets")
    @ApiResponse(responseCode = "200", description = "The tickets")
    @GetMapping("/api/admin/tickets")
    ApiSchemas.Tickets latest(HttpServletRequest request) {
        return new ApiSchemas.Tickets(ticketService.latest(Actor.from(request)));
    }

    @Operation(summary = "Update a ticket")
    @ApiResponse(responseCode = "200", description = "The ticket")
    @PostMapping("/api/admin/tickets/{id}/status")
    TicketView update(
            @PathVariable TicketId id, @RequestBody ApiSchemas.TicketUpdate body, HttpServletRequest request) {
        Checks.valid(body);
        return ticketService.update(id.uuid(), body.status(), body.note(), Actor.from(request));
    }
}
