package com.tomato.payment.domain;

import com.tomato.common.Times;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/** The refund of an order. */
@Entity
@Table(name = "refunds", schema = "payment")
class Refund {
    @Id
    UUID orderId;

    @Column(nullable = false)
    UUID refundId;

    long amountPaise;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    RefundStatus status;

    @Column(nullable = false)
    Instant updatedAt;

    protected Refund() {}

    Refund(Payment payment) {
        this.orderId = payment.orderId;
        this.refundId = UUID.randomUUID();
        this.amountPaise = payment.amountPaise;
        this.status = RefundStatus.PENDING;
        this.updatedAt = Times.now();
    }

    void succeed() {
        status = RefundStatus.SUCCEEDED;
        updatedAt = Times.now();
    }
}
