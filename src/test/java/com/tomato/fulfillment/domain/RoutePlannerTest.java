package com.tomato.fulfillment.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class RoutePlannerTest {
    private Order order(double lat, double lng) {
        var o = new Order();
        o.deliveryLat = lat;
        o.deliveryLng = lng;
        return o;
    }

    @Test
    void onlyCombinesOrdersWithinFiveMinuteBudget() {
        assertEquals(0, RoutePlanner.insertion(List.of(), order(0, .01)));
        assertTrue(RoutePlanner.insertion(List.of(order(0, .01)), order(0, .0101)) >= 0);
        assertEquals(-1, RoutePlanner.insertion(List.of(order(0, .02)), order(0, -.02)));
    }

    @Test
    void aThirdOrderIsDeliveredWhereItIsOnTheWay() {
        assertEquals(1, RoutePlanner.insertion(List.of(order(0, .01), order(0, .02)), order(0, .015)));
    }
}
