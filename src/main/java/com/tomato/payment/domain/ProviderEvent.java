package com.tomato.payment.domain;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

/** A payment event that was already applied. */
@Entity
@Table(name = "provider_events", schema = "payment")
@Immutable
class ProviderEvent {
    @Id
    String id;

    @Column(nullable = false)
    Instant receivedAt;
}
