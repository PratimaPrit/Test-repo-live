package com.tomato.fulfillment.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** One line in the history of an order. */
@Entity
@Table(name = "order_events", schema = "fulfillment")
@Immutable
class OrderEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Column(nullable = false)
    UUID orderId;

    long version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    OrderStatus status;

    @Column(nullable = false)
    String actorId;

    String reason;

    @Column(nullable = false)
    Instant createdAt;

    protected OrderEvent() {}

    OrderEvent(Order order, String actorId, String reason) {
        this.orderId = order.id;
        this.version = order.version;
        this.status = order.status;
        this.actorId = actorId;
        this.reason = reason;
        this.createdAt = order.updatedAt;
    }
}
