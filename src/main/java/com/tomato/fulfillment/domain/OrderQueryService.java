package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.id.*;
import com.tomato.common.security.*;
import com.tomato.fulfillment.*;
import com.tomato.location.*;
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
    private static final List<DelayReason> ON_TIME = List.of(DelayReason.NOT_DELAYED);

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

    private Order find(UUID orderId) {
        return orders.findById(orderId).orElseThrow(ApiException::notFound);
    }

    /** The newest order of a customer. */
    public Optional<UUID> latestOf(UUID customerId) {
        return orders.latestOf(customerId);
    }

    /** The newest orders of a customer, restaurant or rider. */
    public List<OrderView> ordersOf(Actor actor) {
        actor.require(Role.CUSTOMER, Role.RESTAURANT, Role.RIDER);
        var found = actor.is(Role.CUSTOMER)
                ? orders.findTop50ByCustomerIdOrderByCreatedAtDesc(actor.id())
                : actor.is(Role.RESTAURANT)
                        ? orders.findTop50ByRestaurantIdOrderByCreatedAtDesc(actor.id())
                        : orders.findTop50ByRiderIdOrderByCreatedAtDesc(actor.id());
        return found.stream().map(OrderMapper::toView).toList();
    }

    public OrderView view(UUID orderId) {
        return OrderMapper.toView(find(orderId));
    }

    /** The order with its rider and ETA, for someone who may see it. */
    public TrackedOrder tracking(UUID orderId, Actor reader) {
        var order = find(orderId);
        reader.order(order.parties());
        return tracking(order);
    }

    /** The order with its rider and ETA. */
    public TrackedOrder tracking(UUID orderId) {
        return tracking(find(orderId));
    }

    private TrackedOrder tracking(Order order) {
        boolean finished = order.is(OrderStatus.DELIVERED) || order.is(OrderStatus.CANCELLED);
        var rider = finished || order.riderId == null ? null : position(order);
        var view = OrderMapper.toView(order);
        if (!finished) view = withEta(view, remainingTrip(order, rider));
        return new TrackedOrder(view, rider, Instant.now());
    }

    /** Adds the ETA from TomTom, or from the distance if TomTom can't answer. */
    private OrderView withEta(OrderView view, RemainingTrip trip) {
        var driving = traffic.drivingSeconds(trip.route());
        return driving.isPresent()
                ? view.withEta(trip.seconds(driving.getAsLong()), EtaMethod.LIVE_TRAFFIC)
                : view.withEta(trip.estimate(), EtaMethod.DISTANCE_ESTIMATE);
    }

    private RiderPosition position(Order order) {
        try {
            return locations.of(order.riderId, order.evaluation);
        } catch (DataAccessException e) {
            return RiderPosition.unknown(RiderId.of(order.riderId));
        }
    }

    /** The way from the rider, or from the restaurant, to the customer. */
    private RemainingTrip remainingTrip(Order order, RiderPosition rider) {
        var fromRestaurant = RemainingTrip.fromRestaurant(order, Instant.now());
        if (rider == null || !rider.known()) return fromRestaurant;
        var route = new ArrayList<Geo.Point>();
        route.add(new Geo.Point(rider.lat(), rider.lng()));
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
    public DelayReport delays(UUID orderId) {
        return delays(find(orderId));
    }

    private DelayReport delays(Order order) {
        var now = Instant.now();
        var ended = order.deliveredAt != null ? order.deliveredAt : order.cancelledAt;
        boolean cancelled = order.is(OrderStatus.CANCELLED);
        boolean targetPassed = (ended == null ? now : ended).isAfter(order.promisedDeliveryAt);
        boolean late = targetPassed && !cancelled;
        return new DelayReport(
                OrderId.of(order.id),
                order.status,
                late,
                targetPassed,
                cancelled ? ON_TIME : reasons(order, late, now),
                now,
                order.version);
    }

    private List<DelayReason> reasons(Order order, boolean late, Instant now) {
        var reasons = new ArrayList<DelayReason>();
        if (isSlow(order.createdAt, order.paidAt, PAYMENT, late, now)) reasons.add(DelayReason.PAYMENT_PENDING);
        if (isSlow(order.paidAt, order.acceptedAt, ACCEPTANCE, late, now))
            reasons.add(DelayReason.RESTAURANT_ACCEPTANCE_PENDING);
        if (isSlow(order.acceptedAt, order.readyAt, COOKING, late, now)) reasons.add(DelayReason.PREPARATION_DELAY);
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
            if (nobody) reasons.add(DelayReason.NO_AVAILABLE_RIDER);
            if (expired) reasons.add(DelayReason.OFFER_TIMEOUT);
        }
        boolean underway = order.riderId != null && !order.is(OrderStatus.DELIVERED);
        if (underway && position(order).stale()) reasons.add(DelayReason.RIDER_LOCATION_STALE);
        if (late) reasons.add(DelayReason.DELIVERY_DELAY);
        return reasons.isEmpty() ? ON_TIME : reasons;
    }

    private static boolean isSlow(Instant from, Instant to, Duration limit, boolean late, Instant now) {
        return from != null
                && (to == null || late)
                && Duration.between(from, to == null ? now : to).compareTo(limit) > 0;
    }

    /** Lists the delayed orders. */
    public List<DelayReport> delayed(Actor admin) {
        admin.require(Role.ADMIN);
        var now = Times.now();
        var ids = new LinkedHashSet<>(orders.overdue(
                now, now.minus(PAYMENT), now.minus(ACCEPTANCE), now.minus(COOKING), now.minus(RIDER_SEARCH)));
        ids.addAll(orders.withRider());
        return ids.stream()
                .map(this::delays)
                .filter(delay -> !ON_TIME.equals(delay.delay_reasons()))
                .toList();
    }

    /** Counts the assignments of the order. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AssignmentAudit assignmentAudit(UUID orderId, Actor reader) {
        reader.require(Role.CUSTOMER, Role.ADMIN);
        var order = find(orderId);
        reader.order(order.parties());
        return new AssignmentAudit(
                assignments.countByOrderIdAndStatus(order.id, AssignmentStatus.ACTIVE),
                assignments.countByOrderId(order.id));
    }
}
