package com.tomato.identity.domain;

import com.tomato.common.Times;
import jakarta.persistence.*;
import java.time.*;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;

/** A refresh token that was handed out. */
@Entity
@Table(name = "refresh_sessions", schema = "identity")
@DynamicUpdate
class RefreshSession {
    private static final Duration LIFETIME = Duration.ofDays(7);

    @Id
    String tokenHash;

    @Column(nullable = false)
    UUID accountId;

    @Column(nullable = false)
    Instant expiresAt;

    boolean revoked;

    @Column(nullable = false, updatable = false)
    Instant createdAt;

    protected RefreshSession() {}

    RefreshSession(String tokenHash, UUID accountId) {
        this.tokenHash = tokenHash;
        this.accountId = accountId;
        this.revoked = false;
        this.createdAt = Times.now();
        this.expiresAt = createdAt.plus(LIFETIME);
    }
}
