package com.tomato.fulfillment.domain;

import com.tomato.common.Times;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A message waiting to be sent to RabbitMQ. */
@Entity
@Table(name = "outbox", schema = "fulfillment")
class OutboxMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Column(nullable = false, updatable = false)
    String eventType;

    @Column(nullable = false, updatable = false)
    UUID orderId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    Map<String, Object> payload;

    @Column(nullable = false, updatable = false)
    Instant createdAt;

    Instant publishedAt;

    protected OutboxMessage() {}

    OutboxMessage(String eventType, UUID orderId, Map<String, Object> payload) {
        this.eventType = eventType;
        this.orderId = orderId;
        this.payload = payload;
        this.createdAt = Times.now();
    }
}
