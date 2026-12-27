package com.tomato.payment.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.OrdersApi;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Applies payments to orders. */
@Service
public class PaymentService {
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final ProviderEventRepository events;
    private final OrdersApi orders;

    PaymentService(
            PaymentRepository payments, RefundRepository refunds, ProviderEventRepository events, OrdersApi orders) {
        this.payments = payments;
        this.refunds = refunds;
        this.events = events;
        this.orders = orders;
    }

    /** Applies a payment, or returns false if it was already applied. */
    @Transactional
    public boolean apply(String eventId, UUID orderId, long amountPaise) {
        var order = orders.hold(orderId);
        ApiException.require(
                amountPaise == Money.paise(order.get("total")),
                422,
                "AMOUNT_MISMATCH",
                "Payment amount does not match the order.");
        if (events.claim(eventId, Times.now()) == 0) return false;
        if (payments.existsById(orderId)) return true;
        payments.saveAndFlush(new Payment(orderId, eventId, amountPaise));
        orders.paid(orderId);
        return true;
    }

    /** What was paid and refunded for an order. */
    @Transactional(readOnly = true)
    public Map<String, Object> status(String orderId, Actor reader) {
        var order = orders.view(orderId);
        reader.order(order);
        UUID id = Json.id(orderId);
        var paid = payments.findById(id).stream()
                .map(payment -> Json.map(
                        "amount",
                        Money.rupees(payment.amountPaise),
                        "currency",
                        "INR",
                        "created_at",
                        payment.createdAt))
                .toList();
        var returned = refunds.findById(id).stream()
                .map(refund -> Json.map(
                        "refund_id", refund.refundId, "status", refund.status.name(), "updated_at", refund.updatedAt))
                .toList();
        return Json.map(
                "order_id",
                orderId,
                "payment_status",
                order.get("payment_status"),
                "refund_status",
                order.get("refund_status"),
                "payments",
                paid,
                "refunds",
                returned);
    }
}
