package com.tomato.support.domain;

import jakarta.persistence.*;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.*;

/** One change of a ticket, and who made it. */
@Entity
@Table(name = "ticket_audit", schema = "support")
@Immutable
class TicketAudit {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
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
