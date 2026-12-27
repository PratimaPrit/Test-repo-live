package com.tomato.support.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TicketService {
    private final TicketRepository tickets;
    private final TicketAuditRepository audits;
    private final OrderTools tools;

    TicketService(TicketRepository tickets, TicketAuditRepository audits, OrderTools tools) {
        this.tickets = tickets;
        this.audits = audits;
        this.tools = tools;
    }

    public Map<String, Object> open(String orderId, String message, Actor customer) {
        customer.require("customer");
        ApiException.require(message.length() <= 2000, 400, "INVALID_INPUT", "Message is too long.");
        tools.execute("get_order", orderId, customer);
        var ticket = tickets.save(new Ticket(Json.id(orderId), customer, message));
        return Json.map(
                "id",
                ticket.id,
                "order_id",
                orderId,
                "status",
                ticket.status.name(),
                "message",
                "Your request is recorded. This does not cancel or refund the order.");
    }

    public Map<String, Object> read(String id, Actor reader) {
        reader.require("customer", "admin");
        var ticket = tickets.findById(Json.id(id)).orElseThrow(ApiException::notFound);
        reader.self(ticket.customerId.toString());
        return ticket.toView();
    }

    public Map<String, Object> latest(Actor admin) {
        admin.require("admin");
        return Json.map(
                "tickets",
                tickets.findTop100ByOrderByCreatedAtDesc().stream()
                        .map(Ticket::toView)
                        .toList());
    }

    @Transactional
    public Map<String, Object> update(String id, String status, String note, Actor admin) {
        admin.require("admin");
        ApiException.require(note.length() <= 2000, 400, "INVALID_INPUT", "Note is too long.");
        var ticket = tickets.findLockedById(Json.id(id)).orElseThrow(ApiException::notFound);
        ticket.status = parse(status);
        ticket.resolution = note;
        ticket.updatedAt = Times.now();
        audits.save(new TicketAudit(ticket, Json.id(admin.id())));
        return ticket.toView();
    }

    private static TicketStatus parse(String status) {
        try {
            return TicketStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid(
                    "status", "INVALID_INPUT", "status must be one of " + Arrays.toString(TicketStatus.values()) + ".");
        }
    }
}
