package com.tomato.fulfillment.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;

/** An order accepted by a rider. */
@Entity
@Table(name = "assignments", schema = "fulfillment")
@DynamicUpdate
class Assignment {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Column(nullable = false)
    UUID orderId;

    @Column(nullable = false)
    UUID riderId;

    @Column(nullable = false)
    UUID offerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    AssignmentStatus status;

    @Column(nullable = false, updatable = false)
    Instant assignedAt;

    Instant finishedAt;

    protected Assignment() {}

    Assignment(Offer offer) {
        this.orderId = offer.orderId;
        this.riderId = offer.riderId;
        this.offerId = offer.id;
        this.status = AssignmentStatus.ACTIVE;
        this.assignedAt = offer.finishedAt;
    }

    void finish(AssignmentStatus status, Instant now) {
        this.status = status;
        this.finishedAt = now;
    }
}
