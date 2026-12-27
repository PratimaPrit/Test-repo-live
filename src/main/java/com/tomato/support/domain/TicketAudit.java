package com.tomato.support.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** One change of a ticket, and who made it. */
@Entity
@Table(name = "ticket_audit", schema = "support")
@Immutable
class TicketAudit {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Column(nullable = false)
    UUID ticketId;

    @Column(nullable = false)
    UUID actorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    TicketStatus status;

    String note;

    @Column(nullable = false)
    Instant createdAt;

    protected TicketAudit() {}

    TicketAudit(Ticket ticket, UUID actorId) {
        this.ticketId = ticket.id;
        this.actorId = actorId;
        this.status = ticket.status;
        this.note = ticket.resolution;
        this.createdAt = ticket.updatedAt;
    }
}
