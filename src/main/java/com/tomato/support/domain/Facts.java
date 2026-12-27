package com.tomato.support.domain;

import com.tomato.common.id.*;
import com.tomato.fulfillment.*;
import com.tomato.location.RiderPosition;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** The live order, tracking and delay data behind an answer. */
public record Facts(OrderFacts order, TrackingFacts tracking, DelayReport delays) {
    public record OrderFacts(
            OrderId order_id,
            OrderStatus status,
            PaymentStatus payment_status,
            RefundStatus refund_status,
            @Schema(nullable = true) RiderId rider_id,
            long version) {
        static OrderFacts of(OrderView order) {
            return new OrderFacts(
                    order.id(),
                    order.status(),
                    order.payment_status(),
                    order.refund_status(),
                    order.rider_id(),
                    order.version());
        }
    }

    public record TrackingFacts(
            OrderId order_id,
            OrderStatus status,
            @Schema(nullable = true) Long eta_seconds,
            EtaMethod eta_method,
            Instant promised_delivery_at,
            @Schema(nullable = true) RiderId rider_id,
            @Schema(nullable = true) RiderPosition rider,
            Instant as_of,
            long version) {
        static TrackingFacts of(TrackedOrder tracked) {
            var order = tracked.order();
            return new TrackingFacts(
                    order.id(),
                    order.status(),
                    order.eta_seconds(),
                    order.eta_method(),
                    order.promised_delivery_at(),
                    order.rider_id(),
                    tracked.rider(),
                    tracked.as_of(),
                    order.version());
        }
    }

    /** Whether all three were read from the same version of the order. */
    boolean consistent() {
        return order.version() == tracking.version() && order.version() == delays.order_version();
    }
}
