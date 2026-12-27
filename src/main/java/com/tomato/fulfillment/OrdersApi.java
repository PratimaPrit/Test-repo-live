package com.tomato.fulfillment;

import com.tomato.fulfillment.domain.*;
import java.util.*;
import org.springframework.stereotype.Component;

/** What other modules may do with orders, riders and restaurants. */
@Component
public class OrdersApi {
    /** The message sent when an order has changed. */
    public static final String ORDER_CHANGED = "order.changed";

    /** The ETA method when TomTom answered. */
    public static final String LIVE_TRAFFIC = OrderQueryService.LIVE_TRAFFIC;

    private final OrderQueryService queries;
    private final OrderPaymentService payments;
    private final RiderService riders;
    private final RestaurantService restaurants;

    public OrdersApi(
            OrderQueryService queries,
            OrderPaymentService payments,
            RiderService riders,
            RestaurantService restaurants) {
        this.queries = queries;
        this.payments = payments;
        this.riders = riders;
        this.restaurants = restaurants;
    }

    /** The newest order of a customer. */
    public Optional<UUID> latestOf(UUID customerId) {
        return queries.latestOf(customerId);
    }

    public Map<String, Object> view(String orderId) {
        return queries.view(orderId);
    }

    /** The order with its rider and ETA. */
    public Map<String, Object> tracking(String orderId) {
        return queries.tracking(orderId);
    }

    /** Whether the order is late, and why. */
    public Map<String, Object> delays(String orderId) {
        return queries.delays(orderId);
    }

    /** Locks an order until the transaction ends, and returns it. */
    public Map<String, Object> hold(UUID orderId) {
        return payments.hold(orderId);
    }

    /** Marks an order as paid. */
    public void paid(UUID orderId) {
        payments.paid(orderId);
    }

    /** Marks an order as refunded. */
    public void refunded(UUID orderId) {
        payments.refunded(orderId);
    }

    public void addRider(UUID id, int capacity, boolean evaluation) {
        riders.add(id, capacity, evaluation);
    }

    public void addRestaurant(UUID id, double lat, double lng, boolean evaluation) {
        restaurants.add(id, lat, lng, evaluation);
    }
}
