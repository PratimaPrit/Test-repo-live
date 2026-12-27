package com.tomato.fulfillment.domain;

import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.transaction.annotation.Transactional;

interface OutboxRepository extends JpaRepository<OutboxMessage, UUID> {
    List<OutboxMessage> findTop50ByPublishedAtIsNullOrderByCreatedAt();

    @Transactional
    @Modifying
    @Query("update OutboxMessage m set m.publishedAt = :at where m.id = :id")
    void published(UUID id, Instant at);
}
