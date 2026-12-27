package com.tomato.support.domain;

import com.tomato.common.*;
import com.tomato.common.id.*;
import com.tomato.common.security.*;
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

    public TicketOpened open(OrderId orderId, String message, Actor customer) {
        customer.require(Role.CUSTOMER);
        tools.order(orderId, customer);
        var ticket = tickets.save(new Ticket(orderId.uuid(), customer, message));
        return new TicketOpened(
                TicketId.of(ticket.id),
                orderId,
                ticket.status,
                "Your request is recorded. This does not cancel or refund the order.");
    }

    public TicketView read(UUID id, Actor reader) {
        reader.require(Role.CUSTOMER, Role.ADMIN);
        var ticket = tickets.findById(id).orElseThrow(ApiException::notFound);
        reader.self(ticket.customerId);
        return ticket.toView();
    }

    public List<TicketView> latest(Actor admin) {
        admin.require(Role.ADMIN);
        return tickets.findTop100ByOrderByCreatedAtDesc().stream()
                .map(Ticket::toView)
                .toList();
    }

    @Transactional
    public TicketView update(UUID id, TicketStatus status, String note, Actor admin) {
        admin.require(Role.ADMIN);
        var ticket = tickets.findLockedById(id).orElseThrow(ApiException::notFound);
        ticket.status = status;
        ticket.resolution = note;
        ticket.updatedAt = Times.now();
        audits.save(new TicketAudit(ticket, admin.id()));
        return ticket.toView();
    }
}
