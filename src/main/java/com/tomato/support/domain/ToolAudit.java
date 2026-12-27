package com.tomato.support.domain;

import com.tomato.common.Times;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** A lookup made by support. */
@Entity
@Table(name = "tool_audit", schema = "support")
@Immutable
class ToolAudit {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Column(nullable = false)
    UUID actorId;

    @Column(nullable = false)
    UUID orderId;

    @Column(nullable = false)
    String toolName;

    long orderVersion;

    @Column(nullable = false)
    Instant createdAt;

    protected ToolAudit() {}

    ToolAudit(UUID actorId, UUID orderId, String toolName, long orderVersion) {
        this.actorId = actorId;
        this.orderId = orderId;
        this.toolName = toolName;
        this.orderVersion = orderVersion;
        this.createdAt = Times.now();
    }
}
