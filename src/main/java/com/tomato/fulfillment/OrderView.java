package com.tomato.fulfillment;

import com.tomato.common.Point;
import com.tomato.common.id.*;
import com.tomato.common.security.OrderParties;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** An order as the API shows it. */
@Schema(name = "Order")
public record OrderView(
        OrderId id,
        OrderStatus status,
        @Schema(example = "250.00") BigDecimal total,
        @Schema(example = "INR") String currency,
        PaymentStatus payment_status,
        RefundStatus refund_status,
        CustomerId customer_id,
        RestaurantId restaurant_id,
        @Schema(nullable = true) RiderId rider_id,
        Point delivery_location,
        @Schema(nullable = true) String delivery_address,
        List<OrderItem> items,

        @Schema(nullable = true, description = "Seconds until delivery. Null for a cancelled order.")
        Long eta_seconds,

        EtaMethod eta_method,
        Instant promised_delivery_at,
        long version,
        boolean evaluation,
        Instant created_at,
        Instant updated_at) {
    /** Who may see the order. */
    public OrderParties parties() {
        return new OrderParties(
                customer_id.uuid(), restaurant_id.uuid(), rider_id == null ? null : rider_id.uuid(), evaluation);
    }

    public OrderView withEta(long seconds, EtaMethod method) {
        return new OrderView(
                id,
                status,
                total,
                currency,
                payment_status,
                refund_status,
                customer_id,
                restaurant_id,
                rider_id,
                delivery_location,
                delivery_address,
                items,
                seconds,
                method,
                promised_delivery_at,
                version,
                evaluation,
                created_at,
                updated_at);
    }
}
