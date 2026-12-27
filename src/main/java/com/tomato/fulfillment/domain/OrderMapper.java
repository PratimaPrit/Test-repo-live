package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import java.time.Instant;
import java.util.*;

/** Orders as the API shows them. */
final class OrderMapper {
    private OrderMapper() {}

    static Map<String, Object> toView(Order order) {
        return Json.map(
                "id", order.id,
                "status", order.status.name(),
                "total", Money.rupees(order.totalPaise),
                "currency", "INR",
                "payment_status", order.paymentStatus.name(),
                "refund_status", order.refundStatus.name(),
                "customer_id", order.customerId,
                "restaurant_id", order.restaurantId,
                "rider_id", order.riderId,
                "delivery_location", Json.map("lat", order.deliveryLat, "lng", order.deliveryLng),
                "delivery_address", order.deliveryAddress,
                "items", order.cart.get("items"),
                "eta_seconds", etaSeconds(order),
                "eta_method", "DISTANCE_ESTIMATE",
                "promised_delivery_at", order.promisedDeliveryAt,
                "version", order.version,
                "evaluation", order.evaluation,
                "created_at", order.createdAt,
                "updated_at", order.updatedAt);
    }

    private static Long etaSeconds(Order order) {
        if (order.is(OrderStatus.CANCELLED)) return null;
        if (order.is(OrderStatus.DELIVERED)) return 0L;
        return RemainingTrip.fromRestaurant(order, Instant.now()).estimate();
    }
}
