package com.tomato.support.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;
import org.hibernate.annotations.DynamicUpdate;

/** A message from a customer for the support team. */
@Entity
@Table(name = "tickets", schema = "support")
@DynamicUpdate
class Ticket {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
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
        this.customerId = Json.id(customer.id());
        this.evaluation = customer.evaluation();
        this.message = message;
        this.status = TicketStatus.OPEN;
        this.createdAt = Times.now();
        this.updatedAt = createdAt;
    }

    Map<String, Object> toView() {
        return Json.map(
                "id", id,
                "order_id", orderId,
                "customer_id", customerId,
                "evaluation", evaluation,
                "message", message,
                "status", status.name(),
                "resolution", resolution,
                "created_at", createdAt,
                "updated_at", updatedAt);
    }
}
