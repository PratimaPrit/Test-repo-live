package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.id.OfferId;
import com.tomato.common.persistence.DatabaseClock;
import com.tomato.common.security.*;
import com.tomato.fulfillment.OrderStatus;
import com.tomato.location.*;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Finds a rider for every order that is ready. */
@Service
public class DispatchService {
    private static final double[] SEARCH_RADII_KM = {2, 5, 8};
    private static final long RETRY_SECONDS = 5;
    /** How long a rider is not asked again after missing an order. */
    private static final long COOLDOWN_SECONDS = 60;

    private static final List<OfferStatus> PASSED =
            List.of(OfferStatus.EXPIRED, OfferStatus.REJECTED, OfferStatus.REVOKED);
    private final OrderLock lock;
    private final OrderJournal journal;
    private final RiderSlots slots;
    private final OrderRepository orders;
    private final RiderRepository riders;
    private final OfferRepository offers;
    private final AssignmentRepository assignments;
    private final RiderLocations locations;
    private final EntityManager entities;

    DispatchService(
            OrderLock lock,
            OrderJournal journal,
            RiderSlots slots,
            OrderRepository orders,
            RiderRepository riders,
            OfferRepository offers,
            AssignmentRepository assignments,
            RiderLocations locations,
            EntityManager entities) {
        this.lock = lock;
        this.journal = journal;
        this.slots = slots;
        this.orders = orders;
        this.riders = riders;
        this.offers = offers;
        this.assignments = assignments;
        this.locations = locations;
        this.entities = entities;
    }

    /** Offers a waiting order to a rider nearby. */
    void dispatch(UUID orderId) {
        var order = orders.findById(orderId).orElseThrow(ApiException::notFound);
        if (!order.awaitsRider()) return;
        for (double radius : SEARCH_RADII_KM) {
            if (offer(orderId, locations.near(order.pickupLat, order.pickupLng, radius, order.evaluation), radius))
                return;
        }
    }

    /** Offers the order to the first rider with room. */
    boolean offer(UUID orderId, List<NearbyRider> candidates, double radius) {
        return lock.lockedWithTrip(orderId, order -> {
            if (!order.awaitsRider() || offers.existsByOrderIdAndStatus(orderId, OfferStatus.PENDING)) return true;
            var now = Times.now();
            order.latestSearchAt = now;
            order.latestSearchCount = 0;
            order.nextDispatchAt = now.plusSeconds(RETRY_SECONDS);
            for (var candidate : rank(order, candidates, radius)) {
                if (!offerTo(candidate, order)) continue;
                order.latestSearchCount = 1;
                return true;
            }
            return false;
        });
    }

    private boolean offerTo(NearbyRider candidate, Order order) {
        var now = Times.now();
        UUID riderId = riderId(candidate);
        if (!candidate.position().fresh()) return false;
        var rider = riders.lockFree(riderId, order.evaluation, order.restaurantId);
        if (rider.isEmpty()) return false;

        var route = new ArrayList<>(orders.routeOf(riderId));
        if (route.stream().anyMatch(stop -> !stop.is(OrderStatus.READY))) return false;
        int place = RoutePlanner.insertion(route, order);
        if (place < 0) return false;
        route.add(place, order);
        long[] arrivals = RoutePlanner.arrivals(route);
        var position = candidate.position();
        long toPickup = RoutePlanner.secondsToPickup(position.lat(), position.lng(), order);
        if (RoutePlanner.breaksCommitment(route, place, toPickup, arrivals)) return false;

        for (int i = 0; i < arrivals.length; i++) route.get(i).routePosition = i;
        rider.get().reserveSlot(order.restaurantId);
        offers.save(new Offer(order.id, riderId, DatabaseClock.now(entities)));
        order.etaCommitment = now.plusSeconds(toPickup + arrivals[place]);
        return true;
    }

    /**
     * Keeps the riders worth asking, nearest first. In a rush most riders nearby are full, so they are ruled out here
     * with one query. Whoever is left is checked again under a lock.
     */
    private List<NearbyRider> rank(Order order, List<NearbyRider> candidates, double radius) {
        if (candidates.isEmpty()) return candidates;
        var ids = candidates.stream().map(DispatchService::riderId).collect(Collectors.toSet());
        var loads = riders.free(ids, order.evaluation, order.restaurantId).stream()
                .collect(Collectors.toMap(RiderRepository.Load::getId, RiderRepository.Load::getOrders));
        var passed = offers.ridersWho(PASSED, order.id, Times.now().minusSeconds(COOLDOWN_SECONDS));
        var open = candidates.stream()
                .filter(candidate -> loads.containsKey(riderId(candidate)) && !passed.contains(riderId(candidate)))
                .toList();
        if (open.size() < 2) return open;
        long waiting = ordersWaitingAround(order, radius);
        if (waiting <= loads.size()) return open;
        double weight = 2 * Math.min(4, (double) waiting / loads.size());
        return open.stream()
                .sorted(Comparator.comparingDouble(
                        candidate -> candidate.distanceKm() + weight * loads.get(riderId(candidate))))
                .toList();
    }

    private long ordersWaitingAround(Order order, double radius) {
        double lat = order.pickupLat;
        double lng = order.pickupLng;
        double latSpan = radius / 110.574;
        double lngSpan = radius / (111.320 * Math.max(0.1, Math.cos(Math.toRadians(lat))));
        return orders.waitingIn(order.evaluation, lat - latSpan, lat + latSpan, lng - lngSpan, lng + lngSpan).stream()
                .filter(pickup -> Geo.km(lat, lng, pickup.getLat(), pickup.getLng()) <= radius)
                .count();
    }

    /** Gives the order to the rider who accepts. */
    public Acceptance accept(UUID rider, UUID offer, Actor actor) {
        actor.require(Role.RIDER);
        actor.self(rider);
        UUID orderId = offers.orderOf(offer, rider).orElseThrow(ApiException::notFound);
        var location = locations.of(rider, actor.evaluation());
        return lock.lockedWithTrip(
                orderId,
                order -> accept(
                        order,
                        offers.findLockedById(offer).orElseThrow(ApiException::notFound),
                        slots.lock(rider),
                        location));
    }

    private Acceptance accept(Order order, Offer offer, Rider rider, RiderPosition location) {
        if (offer.status == OfferStatus.ACCEPTED) return Acceptance.of(offer);
        ApiException.require(offer.status == OfferStatus.PENDING, 409, "OFFER_EXPIRED", "Offer is no longer active.");
        ApiException.require(location.fresh(), 409, "RIDER_OFFLINE", "Send a fresh location before accepting.");
        ApiException.require(
                order.awaitsRider() && !rider.routeStarted,
                409,
                "ASSIGNMENT_CONFLICT",
                "The order or route is no longer available.");
        ApiException.require(
                RoutePlanner.insertion(orders.carriedBy(rider.id), order) >= 0,
                409,
                "BATCH_INCOMPATIBLE",
                "The route no longer fits the batch delay budget.");
        ApiException.require(offers.isOpen(offer.id), 409, "OFFER_EXPIRED", "Offer acceptance deadline has passed.");
        offer.finish(OfferStatus.ACCEPTED, Times.now());
        rider.takeReservedOrder();
        assignments.save(new Assignment(offer));
        order.riderId = rider.id;
        journal.changed(order, rider.id.toString(), "ASSIGNED");
        return Acceptance.of(offer);
    }

    public Rejection reject(UUID rider, UUID offer, Actor actor) {
        actor.require(Role.RIDER);
        actor.self(rider);
        return lock.lockedWithTrip(offers.orderOf(offer, rider).orElseThrow(ApiException::notFound), order -> {
            slots.finishOffer(offer, OfferStatus.REJECTED);
            return new Rejection(OfferId.of(offer), offers.findById(offer).orElseThrow().status);
        });
    }

    /** Closes an offer whose time is up. */
    void expire(UUID offerId) {
        lock.lockedWithTrip(offers.orderOf(offerId).orElseThrow(ApiException::notFound), order -> {
            if (!offers.isOpen(offerId)) slots.finishOffer(offerId, OfferStatus.EXPIRED);
            return null;
        });
    }

    /** Queues a waiting order again. */
    void retry(UUID orderId) {
        lock.locked(orderId, order -> {
            if (order.awaitsRider() && !offers.existsByOrderIdAndStatus(orderId, OfferStatus.PENDING))
                journal.queueDispatch(order);
            return null;
        });
    }

    private static UUID riderId(NearbyRider candidate) {
        return candidate.position().rider_id().uuid();
    }
}
