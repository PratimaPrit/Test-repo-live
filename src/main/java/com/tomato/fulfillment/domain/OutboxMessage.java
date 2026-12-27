package com.tomato.fulfillment.domain;

import com.tomato.common.Times;
import com.tomato.fulfillment.OrderMessage;
import jakarta.persistence.*;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.*;
import org.hibernate.type.SqlTypes;

/** A message waiting to be sent to RabbitMQ. */
@Entity
@Table(name = "outbox", schema = "fulfillment")
class OutboxMessage {
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    UUID id;

    @Column(nullable = false, updatable = false)
    String eventType;

    @Column(nullable = false, updatable = false)
    UUID orderId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    OrderMessage.Data payload;

    @Column(nullable = false, updatable = false)
    Instant createdAt;

    Instant publishedAt;

    protected OutboxMessage() {}

    OutboxMessage(String eventType, UUID orderId) {
        this.eventType = eventType;
        this.orderId = orderId;
        this.payload = new OrderMessage.Data(orderId);
        this.createdAt = Times.now();
    }
}
