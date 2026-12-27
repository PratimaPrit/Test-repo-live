package com.tomato.fulfillment.domain;

import com.tomato.common.Geo;
import java.time.*;
import java.util.List;

/** The time and the route left until an order is delivered. */
record RemainingTrip(long preparationSeconds, List<Geo.Point> route) {
    private static final long ACCEPTANCE_SECONDS = 120;
    private static final long COOKING_SECONDS = 900;
    private static final long LEAST_COOKING_SECONDS = 120;
    private static final long COLLECTION_SECONDS = 240;

    /** The trip from the restaurant to the customer. */
    static RemainingTrip fromRestaurant(Order order, Instant now) {
        long preparation = switch (order.status) {
            case PLACED -> ACCEPTANCE_SECONDS + COOKING_SECONDS + COLLECTION_SECONDS;
            case ACCEPTED -> cookingLeft(order, now) + COLLECTION_SECONDS;
            case READY -> COLLECTION_SECONDS;
            default -> 0;
        };
        return new RemainingTrip(
                preparation,
                List.of(
                        new Geo.Point(order.pickupLat, order.pickupLng),
                        new Geo.Point(order.deliveryLat, order.deliveryLng)));
    }

    private static long cookingLeft(Order order, Instant now) {
        long cooked = Duration.between(order.acceptedAt, now).toSeconds();
        return Math.max(LEAST_COOKING_SECONDS, COOKING_SECONDS - cooked);
    }

    /** Seconds until delivery with this driving time. */
    long seconds(long driving) {
        return preparationSeconds + driving + (route.size() - 1) * RoutePlanner.STOP_SECONDS;
    }

    /** Seconds until delivery, worked out from the distance. */
    long estimate() {
        long driving = 0;
        for (int i = 1; i < route.size(); i++) {
            var from = route.get(i - 1);
            var to = route.get(i);
            driving += Geo.seconds(from.lat(), from.lng(), to.lat(), to.lng());
        }
        return seconds(driving);
    }
}
