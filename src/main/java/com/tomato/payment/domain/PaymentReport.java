package com.tomato.payment.domain;

import com.tomato.common.id.*;
import com.tomato.fulfillment.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** What was paid and refunded for an order. */
@Schema(name = "PaymentStatus")
public record PaymentReport(
        OrderId order_id,
        PaymentStatus payment_status,
        com.tomato.fulfillment.RefundStatus refund_status,
        List<Paid> payments,
        List<Refunded> refunds) {
    @Schema(name = "Payment")
    public record Paid(BigDecimal amount, String currency, Instant created_at) {}

    @Schema(name = "Refund")
    public record Refunded(RefundId refund_id, RefundStatus status, Instant updated_at) {}
}
