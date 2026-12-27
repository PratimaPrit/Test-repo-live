package com.tomato.support.domain;

import com.tomato.common.id.*;
import com.tomato.fulfillment.*;
import com.tomato.support.domain.Facts.*;
import java.time.*;
import java.util.*;

/** Facts about an order, for tests. */
final class TestFacts {
    static final OrderId ORDER = OrderId.of(UUID.randomUUID());

    private TestFacts() {}

    static Facts of(
            OrderStatus status,
            boolean rider,
            EtaMethod method,
            long eta,
            boolean late,
            Duration toPromise,
            DelayReason... reasons) {
        var riderId = rider ? RiderId.of(UUID.randomUUID()) : null;
        var now = Instant.now();
        var paid = status == OrderStatus.PLACED ? PaymentStatus.PENDING : PaymentStatus.SUCCEEDED;
        return new Facts(
                new OrderFacts(ORDER, status, paid, RefundStatus.PENDING, riderId, 1),
                new TrackingFacts(ORDER, status, eta, method, now.plus(toPromise), riderId, null, now, 1),
                new DelayReport(ORDER, status, late, late, List.of(reasons), now, 1));
    }

    /** An order that waits for a rider and is on time. */
    static Facts ready() {
        return of(
                OrderStatus.READY,
                false,
                EtaMethod.DISTANCE_ESTIMATE,
                120,
                false,
                Duration.ofMinutes(40),
                DelayReason.NOT_DELAYED);
    }
}
