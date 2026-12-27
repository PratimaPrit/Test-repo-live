package com.tomato.payment.domain;

import com.tomato.common.Times;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** The payment of an order. */
@Entity
@Table(name = "payments", schema = "payment")
@Immutable
class Payment {
    @Id
    UUID orderId;

    @Column(nullable = false)
    String eventId;

    long amountPaise;

    @Column(nullable = false)
    Instant createdAt;

    protected Payment() {}

    Payment(UUID orderId, String eventId, long amountPaise) {
        this.orderId = orderId;
        this.eventId = eventId;
        this.amountPaise = amountPaise;
        this.createdAt = Times.now();
    }
}
