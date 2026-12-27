package com.tomato.fulfillment.domain;

import jakarta.persistence.*;
import java.util.*;
import org.hibernate.annotations.*;
import org.hibernate.type.SqlTypes;

/** The answer given to an Idempotency-Key. */
@Entity
@Table(name = "idempotent_requests", schema = "fulfillment")
@Immutable
@IdClass(IdempotentRequest.Key.class)
class IdempotentRequest {
    record Key(UUID customerId, String key) {}

    @Id
    UUID customerId;

    @Id
    @Column(name = "key")
    String key;

    @Column(nullable = false)
    String fingerprint;

    @Column(nullable = false)
    UUID orderId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    Map<String, Object> response;

    protected IdempotentRequest() {}

    IdempotentRequest(Key key, String fingerprint, UUID orderId, Map<String, Object> response) {
        this.customerId = key.customerId();
        this.key = key.key();
        this.fingerprint = fingerprint;
        this.orderId = orderId;
        this.response = response;
    }
}
