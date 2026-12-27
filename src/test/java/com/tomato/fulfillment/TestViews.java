package com.tomato.fulfillment;

import com.tomato.common.Point;
import com.tomato.common.id.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Orders as the API shows them, for tests of other modules. */
public final class TestViews {
    private TestViews() {}

    /** A test order that is ready and waits for a rider. */
    public static OrderView order(UUID id, UUID customer) {
        var now = Instant.now();
        return new OrderView(
                OrderId.of(id),
                OrderStatus.READY,
                BigDecimal.valueOf(125),
                "INR",
                PaymentStatus.SUCCEEDED,
                RefundStatus.NOT_REQUIRED,
                CustomerId.of(customer),
                RestaurantId.of(UUID.randomUUID()),
                null,
                new Point(0d, 0d),
                null,
                List.of(),
                123L,
                EtaMethod.DISTANCE_ESTIMATE,
                now.plusSeconds(2400),
                1,
                true,
                now,
                now);
    }
}
