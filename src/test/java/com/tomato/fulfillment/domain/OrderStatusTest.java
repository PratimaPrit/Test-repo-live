package com.tomato.fulfillment.domain;

import static com.tomato.fulfillment.OrderStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tomato.fulfillment.OrderStatus;
import java.util.*;
import org.junit.jupiter.api.Test;

class OrderStatusTest {
    @Test
    void onlyTheseMovesAreLegal() {
        var legal = Map.of(
                PLACED,
                Set.of(ACCEPTED, CANCELLED),
                ACCEPTED,
                Set.of(READY, CANCELLED),
                READY,
                Set.of(PICKED_UP),
                PICKED_UP,
                Set.of(DELIVERED),
                DELIVERED,
                Set.of(),
                CANCELLED,
                Set.of());
        for (var from : OrderStatus.values())
            for (var to : OrderStatus.values())
                assertEquals(legal.get(from).contains(to), from.canMoveTo(to), from + " to " + to);
    }
}
