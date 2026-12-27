package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.id.*;
import com.tomato.fulfillment.*;
import java.time.Instant;

/** Orders as the API shows them. */
final class OrderMapper {
    private OrderMapper() {}

    static OrderView toView(Order order) {
        return new OrderView(
                OrderId.of(order.id),
                order.status,
                Money.rupees(order.totalPaise),
                "INR",
                order.paymentStatus,
                order.refundStatus,
                CustomerId.of(order.customerId),
                RestaurantId.of(order.restaurantId),
                RiderId.of(order.riderId),
                new Point(order.deliveryLat, order.deliveryLng),
                order.deliveryAddress,
                order.cart.toView(),
                etaSeconds(order),
                EtaMethod.DISTANCE_ESTIMATE,
                order.promisedDeliveryAt,
                order.version,
                order.evaluation,
                order.createdAt,
                order.updatedAt);
    }

    private static Long etaSeconds(Order order) {
        if (order.is(OrderStatus.CANCELLED)) return null;
        if (order.is(OrderStatus.DELIVERED)) return 0L;
        return RemainingTrip.fromRestaurant(order, Instant.now()).estimate();
    }
}
