package com.tomato.fulfillment.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;

interface OrderRepository extends JpaRepository<Order, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Order> findLockedById(UUID id);

    @Query("select o.restaurantId from Order o where o.id = :id")
    Optional<UUID> restaurantOf(UUID id);

    @Query("select o.id from Order o where o.customerId = :customerId order by o.createdAt desc limit 1")
    Optional<UUID> latestOf(UUID customerId);

    List<Order> findTop50ByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    List<Order> findTop50ByRestaurantIdOrderByCreatedAtDesc(UUID restaurantId);

    List<Order> findTop50ByRiderIdOrderByCreatedAtDesc(UUID riderId);

    /** Orders the rider carries, in delivery order. */
    @Query(
            "select o from Order o where o.riderId = :riderId and o.status in (READY, PICKED_UP) order by o.routePosition, o.createdAt")
    List<Order> carriedBy(UUID riderId);

    /** Orders the rider carries or was offered. */
    @Query("""
        select o from Order o
        where o.status in (READY, PICKED_UP)
          and (o.riderId = :riderId
            or exists (select 1 from Offer f where f.orderId = o.id and f.riderId = :riderId and f.status = PENDING))
        order by o.routePosition, o.createdAt
        """)
    List<Order> routeOf(UUID riderId);

    interface Pickup {
        double getLat();

        double getLng();
    }

    /** Pickup places of orders waiting for a rider. */
    @Query("""
        select o.pickupLat as lat, o.pickupLng as lng from Order o
        where o.status = READY and o.riderId is null and o.evaluation = :evaluation
          and not exists (select 1 from Offer f where f.orderId = o.id and f.status = PENDING)
          and o.pickupLat between :south and :north and o.pickupLng between :west and :east
        """)
    List<Pickup> waitingIn(boolean evaluation, double south, double north, double west, double east);

    @Query(
            "select o.id from Order o where o.status = READY and o.riderId is null and o.nextDispatchAt <= :now order by o.nextDispatchAt limit 100")
    List<UUID> dueForDispatch(Instant now);

    /** Late or stuck orders, oldest first. */
    @Query("""
        select o.id from Order o
        where o.status not in (DELIVERED, CANCELLED)
          and (o.promisedDeliveryAt < :now
            or (o.paymentStatus = PENDING and o.createdAt < :unpaidSince)
            or (o.status = PLACED and o.paidAt < :unansweredSince)
            or (o.status = ACCEPTED and o.acceptedAt < :cookingSince)
            or (o.status = READY and o.riderId is null and o.readyAt < :waitingSince))
        order by o.createdAt limit 200
        """)
    List<UUID> overdue(
            Instant now, Instant unpaidSince, Instant unansweredSince, Instant cookingSince, Instant waitingSince);

    @Query(
            "select o.id from Order o where o.riderId is not null and o.status in (READY, PICKED_UP) order by o.createdAt limit 200")
    List<UUID> withRider();
}
