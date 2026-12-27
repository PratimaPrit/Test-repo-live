package com.tomato.fulfillment.domain;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.*;
import org.springframework.data.jpa.repository.*;

interface RiderRepository extends JpaRepository<Rider, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Rider> findLockedById(UUID id);

    /** Locks the rider if there is room for one more order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
        select r from Rider r
        where r.id = :id and r.evaluation = :evaluation
          and r.reserved + r.assigned < r.capacity and not r.routeStarted
          and (r.routeRestaurantId is null or r.routeRestaurantId = :restaurantId)
        """)
    Optional<Rider> lockFree(UUID id, boolean evaluation, UUID restaurantId);

    interface Load {
        UUID getId();

        int getOrders();
    }

    /** Finds the riders with room. */
    @Query("""
        select r.id as id, r.reserved + r.assigned as orders from Rider r
        where r.id in :ids and r.evaluation = :evaluation
          and r.reserved + r.assigned < r.capacity and not r.routeStarted
          and (r.routeRestaurantId is null or r.routeRestaurantId = :restaurantId)
        """)
    List<Load> free(Collection<UUID> ids, boolean evaluation, UUID restaurantId);
}
