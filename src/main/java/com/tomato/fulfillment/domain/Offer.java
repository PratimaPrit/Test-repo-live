package com.tomato.fulfillment.domain;

import jakarta.persistence.*;
import jakarta.persistence.Table;
import java.time.*;
import java.util.UUID;
import org.hibernate.annotations.*;

/** An order offered to one rider. */
@Entity
@Table(name = "offers", schema = "fulfillment")
@DynamicUpdate
class Offer {
    static final Duration LIFETIME = Duration.ofSeconds(30);

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    UUID id;

    @Column(nullable = false)
    UUID orderId;

    @Column(nullable = false)
    UUID riderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    OfferStatus status;

    @Column(nullable = false, updatable = false)
    Instant createdAt;

    @Column(nullable = false, updatable = false)
    Instant expiresAt;

    Instant finishedAt;

    protected Offer() {}

    Offer(UUID orderId, UUID riderId, Instant databaseNow) {
        this.orderId = orderId;
        this.riderId = riderId;
        this.status = OfferStatus.PENDING;
        this.createdAt = databaseNow;
        this.expiresAt = databaseNow.plus(LIFETIME);
    }

    void finish(OfferStatus status, Instant now) {
        this.status = status;
        this.finishedAt = now;
    }
}
