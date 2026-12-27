package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import com.tomato.location.RiderLocations;
import java.time.*;
import java.util.*;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Reads orders, their ETA and their delays. */
@Service
public class OrderQueryService {
    /** How long each stage may take before it counts as a delay. */
    private static final Duration PAYMENT = Duration.ofMinutes(5);

    private static final Duration ACCEPTANCE = Duration.ofMinutes(2);
    private static final Duration COOKING = Duration.ofMinutes(20);
    private static final Duration RIDER_SEARCH = Duration.ofMinutes(2);
    private static final List<String> ON_TIME = List.of("NOT_DELAYED");
    /** The ETA method when TomTom answered. */
    public static final String LIVE_TRAFFIC = "LIVE_TRAFFIC";

    private final OrderRepository orders;
    private final OfferRepository offers;
    private final AssignmentRepository assignments;
    private final RiderLocations locations;
    private final TrafficClient traffic;

    OrderQueryService(
            OrderRepository orders,
            OfferRepository offers,
            AssignmentRepository assignments,
            RiderLocations locations,
            TrafficClient traffic) {
        this.orders = orders;
        this.offers = offers;
        this.assignments = assignments;
        this.locations = locations;
        this.traffic = traffic;
    }

    private Order find(String orderId) {
        return orders.findById(Json.id(orderId)).orElseThrow(ApiException::notFound);
    }

    /** The newest order of a customer. */
    public Optional<UUID> latestOf(UUID customerId) {
        return orders.latestOf(customerId);
    }

    /** The newest orders of a customer, restaurant or rider. */
    public List<Map<String, Object>> ordersOf(Actor actor) {
        actor.require("customer", "restaurant", "rider");
        var id = Json.id(actor.id());
        var found = actor.is("customer")
                ? orders.findTop50ByCustomerIdOrderByCreatedAtDesc(id)
                : actor.is("restaurant")
                        ? orders.findTop50ByRestaurantIdOrderByCreatedAtDesc(id)
                        : orders.findTop50ByRiderIdOrderByCreatedAtDesc(id);
        return found.stream().map(OrderMapper::toView).toList();
    }

    public Map<String, Object> view(String orderId) {
        return OrderMapper.toView(find(orderId));
    }

    /** The order with its rider and ETA, for someone who may see it. */
    public Map<String, Object> view(String orderId, Actor reader) {
        var order = find(orderId);
        reader.order(order.parties());
        var view = tracking(order);
        view.remove("as_of");
        return view;
    }

    /** The order with its rider and ETA. */
    public Map<String, Object> tracking(String orderId) {
        return tracking(find(orderId));
    }

    private Map<String, Object> tracking(Order order) {
        boolean finished = order.is(OrderStatus.DELIVERED) || order.is(OrderStatus.CANCELLED);
        var rider = finished || order.riderId == null ? null : position(order);
        var view = OrderMapper.toView(order);
        view.put("rider", rider);
        view.put("as_of", Instant.now().toString());
        if (!finished) addEta(view, remainingTrip(order, rider));
        return view;
    }

    /** Adds the ETA from TomTom, or from the distance if TomTom can't answer. */
    private void addEta(Map<String, Object> view, RemainingTrip trip) {
        var driving = traffic.drivingSeconds(trip.route());
        view.put("eta_seconds", driving.isPresent() ? trip.seconds(driving.getAsLong()) : trip.estimate());
        if (driving.isPresent()) view.put("eta_method", LIVE_TRAFFIC);
    }

    private Map<String, Object> position(Order order) {
        try {
            return locations.of(order.riderId, order.evaluation);
        } catch (DataAccessException e) {
            return Json.map("rider_id", order.riderId, "stale", true, "online", false);
        }
    }

    /** The way from the rider, or from the restaurant, to the customer. */
    private RemainingTrip remainingTrip(Order order, Map<String, Object> rider) {
        var fromRestaurant = RemainingTrip.fromRestaurant(order, Instant.now());
        if (rider == null || rider.get("lat") == null) return fromRestaurant;
        var route = new ArrayList<Geo.Point>();
        route.add(new Geo.Point((double) rider.get("lat"), (double) rider.get("lng")));
        boolean onBoard = order.is(OrderStatus.PICKED_UP);
        if (!onBoard) route.add(new Geo.Point(order.pickupLat, order.pickupLng));
        for (var stop : orders.carriedBy(order.riderId)) {
            if (onBoard && !stop.is(OrderStatus.PICKED_UP)) continue;
            route.add(new Geo.Point(stop.deliveryLat, stop.deliveryLng));
            if (stop.id.equals(order.id)) return new RemainingTrip(0, route);
        }
        return fromRestaurant;
    }

    /** Whether the order is late, and why. */
    public Map<String, Object> delays(String orderId) {
        var order = find(orderId);
        var now = Instant.now();
        var ended = order.deliveredAt != null ? order.deliveredAt : order.cancelledAt;
        boolean cancelled = order.is(OrderStatus.CANCELLED);
        boolean targetPassed = (ended == null ? now : ended).isAfter(order.promisedDeliveryAt);
        boolean late = targetPassed && !cancelled;
        return Json.map(
                "order_id",
                orderId,
                "status",
                order.status.name(),
                "is_late",
                late,
                "target_passed",
                targetPassed,
                "delay_reasons",
                cancelled ? ON_TIME : reasons(order, late, now),
                "as_of",
                now.toString(),
                "order_version",
                order.version);
    }

    private List<String> reasons(Order order, boolean late, Instant now) {
        var reasons = new ArrayList<String>();
        if (isSlow(order.createdAt, order.paidAt, PAYMENT, late, now)) reasons.add("PAYMENT_PENDING");
        if (isSlow(order.paidAt, order.acceptedAt, ACCEPTANCE, late, now)) reasons.add("RESTAURANT_ACCEPTANCE_PENDING");
        if (isSlow(order.acceptedAt, order.readyAt, COOKING, late, now)) reasons.add("PREPARATION_DELAY");
        var assignedAt = order.riderId == null
                ? null
                : assignments
                        .findFirstByOrderIdOrderByAssignedAtDesc(order.id)
                        .map(assignment -> assignment.assignedAt)
                        .orElse(null);
        if (isSlow(order.readyAt, assignedAt, RIDER_SEARCH, late, now)) {
            boolean expired = offers.existsByOrderIdAndStatus(order.id, OfferStatus.EXPIRED);
            boolean declined = offers.existsByOrderIdAndStatus(order.id, OfferStatus.REJECTED);
            boolean nobody = assignedAt == null
                    ? order.latestSearchCount != null && order.latestSearchCount == 0
                    : !expired && !declined;
            if (nobody) reasons.add("NO_AVAILABLE_RIDER");
            if (expired) reasons.add("OFFER_TIMEOUT");
        }
        boolean underway = order.riderId != null && !order.is(OrderStatus.DELIVERED);
        if (underway && Boolean.TRUE.equals(position(order).get("stale"))) reasons.add("RIDER_LOCATION_STALE");
        if (late) reasons.add("DELIVERY_DELAY");
        return reasons.isEmpty() ? ON_TIME : reasons;
    }

    private static boolean isSlow(Instant from, Instant to, Duration limit, boolean late, Instant now) {
        return from != null
                && (to == null || late)
                && Duration.between(from, to == null ? now : to).compareTo(limit) > 0;
    }

    /** Lists the delayed orders. */
    public List<Map<String, Object>> delayed(Actor admin) {
        admin.require("admin");
        var now = Times.now();
        var ids = new LinkedHashSet<>(orders.overdue(
                now, now.minus(PAYMENT), now.minus(ACCEPTANCE), now.minus(COOKING), now.minus(RIDER_SEARCH)));
        ids.addAll(orders.withRider());
        return ids.stream()
                .map(id -> delays(id.toString()))
                .filter(delay -> !ON_TIME.equals(delay.get("delay_reasons")))
                .toList();
    }

    /** Counts the assignments of the order. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> assignmentAudit(String orderId, Actor reader) {
        reader.require("customer", "admin");
        var order = find(orderId);
        reader.order(order.parties());
        return Json.map(
                "active_assignments", assignments.countByOrderIdAndStatus(order.id, AssignmentStatus.ACTIVE),
                "total_assignments", assignments.countByOrderId(order.id));
    }
}
