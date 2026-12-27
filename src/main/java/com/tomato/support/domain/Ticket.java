package com.tomato.support.domain;

import com.tomato.common.Times;
import com.tomato.common.id.*;
import com.tomato.common.security.Actor;
import jakarta.persistence.*;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.*;

/** A message from a customer for the support team. */
@Entity
@Table(name = "tickets", schema = "support")
@DynamicUpdate
class Ticket {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    UUID id;

    @Column(nullable = false)
    UUID orderId;

    @Column(nullable = false)
    UUID customerId;

    boolean evaluation;

    @Column(nullable = false)
    String message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    TicketStatus status;

    String resolution;

    @Column(nullable = false, updatable = false)
    Instant createdAt;

    @Column(nullable = false)
    Instant updatedAt;

    protected Ticket() {}

    Ticket(UUID orderId, Actor customer, String message) {
        this.orderId = orderId;
        this.customerId = customer.id();
        this.evaluation = customer.evaluation();
        this.message = message;
        this.status = TicketStatus.OPEN;
        this.createdAt = Times.now();
        this.updatedAt = createdAt;
    }

    TicketView toView() {
        return new TicketView(
                TicketId.of(id),
                OrderId.of(orderId),
                CustomerId.of(customerId),
                evaluation,
                message,
                status,
                resolution,
                createdAt,
                updatedAt);
    }
}
