package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.persistence.DatabaseClock;
import com.tomato.common.security.Actor;
import com.tomato.location.RiderLocations;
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
    boolean offer(UUID orderId, List<Map<String, Object>> candidates, double radius) {
        return lock.locked(orderId, order -> {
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

    private boolean offerTo(Map<String, Object> candidate, Order order) {
        var now = Times.now();
        UUID riderId = riderId(candidate);
        if (!RiderLocations.isFresh(candidate)) return false;
        if (offers.existsByOrderIdAndRiderIdAndStatusInAndFinishedAtAfter(
                order.id, riderId, PASSED, now.minusSeconds(COOLDOWN_SECONDS))) return false;
        var rider = riders.lockFree(riderId, order.evaluation, order.restaurantId);
        if (rider.isEmpty()) return false;

        var route = new ArrayList<>(orders.routeOf(riderId));
        if (route.stream().anyMatch(stop -> !stop.is(OrderStatus.READY))) return false;
        int position = RoutePlanner.insertion(route, order);
        if (position < 0) return false;
        route.add(position, order);
        long[] arrivals = RoutePlanner.arrivals(route);
        long toPickup =
                RoutePlanner.secondsToPickup((double) candidate.get("lat"), (double) candidate.get("lng"), order);
        if (RoutePlanner.breaksCommitment(route, position, toPickup, arrivals)) return false;

        for (int i = 0; i < arrivals.length; i++) route.get(i).routePosition = i;
        rider.get().reserveSlot(order.restaurantId);
        offers.save(new Offer(order.id, riderId, DatabaseClock.now(entities)));
        order.etaCommitment = now.plusSeconds(toPickup + arrivals[position]);
        return true;
    }

    /** Sorts the riders, nearest first. */
    private List<Map<String, Object>> rank(Order order, List<Map<String, Object>> candidates, double radius) {
        if (candidates.size() < 2) return candidates;
        var ids = candidates.stream().map(DispatchService::riderId).collect(Collectors.toSet());
        var loads = riders.free(ids, order.evaluation, order.restaurantId).stream()
                .collect(Collectors.toMap(RiderRepository.Load::getId, RiderRepository.Load::getOrders));
        long waiting = ordersWaitingAround(order, radius);
        if (loads.isEmpty() || waiting <= loads.size()) return candidates;
        double weight = 2 * Math.min(4, (double) waiting / loads.size());
        return candidates.stream()
                .sorted(Comparator.comparingDouble(candidate ->
                        (double) candidate.get("distance_km") + weight * loads.getOrDefault(riderId(candidate), 0)))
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
    public Map<String, Object> accept(String riderId, String offerId, Actor actor) {
        actor.require("rider");
        actor.self(riderId);
        UUID rider = Json.id(riderId);
        UUID offer = Json.id(offerId);
        UUID orderId = offers.orderOf(offer, rider).orElseThrow(ApiException::notFound);
        var location = locations.of(rider, actor.evaluation());
        return lock.locked(
                orderId,
                order -> accept(
                        order,
                        offers.findLockedById(offer).orElseThrow(ApiException::notFound),
                        slots.lock(rider),
                        location));
    }

    private Map<String, Object> accept(Order order, Offer offer, Rider rider, Map<String, Object> location) {
        if (offer.status == OfferStatus.ACCEPTED) return acceptance(offer);
        ApiException.require(offer.status == OfferStatus.PENDING, 409, "OFFER_EXPIRED", "Offer is no longer active.");
        ApiException.require(
                RiderLocations.isFresh(location), 409, "RIDER_OFFLINE", "Send a fresh location before accepting.");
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
        return acceptance(offer);
    }

    public Map<String, Object> reject(String riderId, String offerId, Actor actor) {
        actor.require("rider");
        actor.self(riderId);
        UUID offer = Json.id(offerId);
        return lock.locked(offers.orderOf(offer, Json.id(riderId)).orElseThrow(ApiException::notFound), order -> {
            slots.finishOffer(offer, OfferStatus.REJECTED);
            return Json.map(
                    "offer_id",
                    offer,
                    "status",
                    offers.findById(offer).orElseThrow().status.name());
        });
    }

    /** Closes an offer whose time is up. */
    void expire(UUID offerId) {
        lock.locked(offers.orderOf(offerId).orElseThrow(ApiException::notFound), order -> {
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

    private static UUID riderId(Map<String, Object> candidate) {
        return UUID.fromString((String) candidate.get("rider_id"));
    }

    private static Map<String, Object> acceptance(Offer offer) {
        return Json.map(
                "offer_id",
                offer.id,
                "order_id",
                offer.orderId,
                "rider_id",
                offer.riderId,
                "assignment_status",
                "ACCEPTED",
                "assigned_at",
                offer.finishedAt);
    }
}
