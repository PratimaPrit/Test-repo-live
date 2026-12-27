package com.tomato.fulfillment.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;

interface OfferRepository extends JpaRepository<Offer, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Offer> findLockedById(UUID id);

    @Query("select o.orderId from Offer o where o.id = :id")
    Optional<UUID> orderOf(UUID id);

    @Query("select o.orderId from Offer o where o.id = :id and o.riderId = :riderId")
    Optional<UUID> orderOf(UUID id, UUID riderId);

    @Query("select o.id from Offer o where o.riderId = :riderId and o.status = PENDING")
    List<UUID> pendingWith(UUID riderId);

    boolean existsByOrderIdAndStatus(UUID orderId, OfferStatus status);

    /** Riders whose offer for this order recently ended this way. */
    @Query(
            "select o.riderId from Offer o where o.orderId = :orderId and o.status in :statuses and o.finishedAt > :after")
    Set<UUID> ridersWho(Collection<OfferStatus> statuses, UUID orderId, Instant after);

    long countByRiderIdAndStatus(UUID riderId, OfferStatus status);

    @Query("""
        select new com.tomato.fulfillment.domain.OpenOffer(f.id, f.orderId) from Offer f join Order o on o.id = f.orderId
        where f.riderId = :riderId and f.status = PENDING
          and f.expiresAt > function(clock_timestamp as Instant) and o.evaluation = :evaluation
        order by f.createdAt
        """)
    List<OpenOffer> openFor(UUID riderId, boolean evaluation);

    /** Whether the offer can still be accepted. */
    @Query(
            "select count(o) = 1 from Offer o where o.id = :id and o.status = PENDING and o.expiresAt > function(clock_timestamp as Instant)")
    boolean isOpen(UUID id);

    @Query(
            "select o.id from Offer o where o.status = PENDING and o.expiresAt <= function(clock_timestamp as Instant) order by o.expiresAt limit 100")
    List<UUID> expired();
}
