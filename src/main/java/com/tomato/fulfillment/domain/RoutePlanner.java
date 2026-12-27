package com.tomato.fulfillment.domain;

import com.tomato.common.Geo;
import java.time.*;
import java.util.*;

/** Fits orders of one restaurant into a single trip. */
final class RoutePlanner {
    /** The longest extra wait for a shared trip. */
    private static final long DETOUR_SECONDS = 300;

    /** Parking and handing over the food. */
    static final long STOP_SECONDS = 120;

    private RoutePlanner() {}

    /** Finds the best place for the order on the route, or -1. */
    static int insertion(List<Order> route, Order added) {
        int best = -1;
        long bestTotal = Long.MAX_VALUE;
        for (int position = 0; position <= route.size(); position++) {
            var tried = new ArrayList<>(route);
            tried.add(position, added);
            long[] arrivals = arrivals(tried);
            boolean fits = true;
            long total = 0;
            for (int i = 0; i < arrivals.length; i++) {
                fits &= arrivals[i] - direct(tried.get(i)) <= DETOUR_SECONDS;
                total += arrivals[i];
            }
            if (fits && total <= bestTotal) {
                best = position;
                bestTotal = total;
            }
        }
        return best;
    }

    /** Seconds from pickup to each delivery. */
    static long[] arrivals(List<Order> route) {
        var arrivals = new long[route.size()];
        for (int i = 0; i < arrivals.length; i++)
            arrivals[i] = i == 0 ? direct(route.getFirst()) : arrivals[i - 1] + leg(route.get(i - 1), route.get(i));
        return arrivals;
    }

    static long secondsToPickup(double lat, double lng, Order order) {
        return Geo.seconds(lat, lng, order.pickupLat, order.pickupLng) + STOP_SECONDS;
    }

    /** Whether the added order makes another one too late. */
    static boolean breaksCommitment(List<Order> route, int added, long secondsToPickup, long[] arrivals) {
        var pickup = Instant.now().plusSeconds(secondsToPickup);
        for (int i = 0; i < arrivals.length; i++) {
            var promised = route.get(i).etaCommitment;
            if (i != added
                    && promised != null
                    && pickup.plusSeconds(arrivals[i]).isAfter(promised.plusSeconds(DETOUR_SECONDS))) return true;
        }
        return false;
    }

    private static long direct(Order order) {
        return Geo.seconds(order.pickupLat, order.pickupLng, order.deliveryLat, order.deliveryLng) + STOP_SECONDS;
    }

    private static long leg(Order from, Order to) {
        return Geo.seconds(from.deliveryLat, from.deliveryLng, to.deliveryLat, to.deliveryLng) + STOP_SECONDS;
    }
}
