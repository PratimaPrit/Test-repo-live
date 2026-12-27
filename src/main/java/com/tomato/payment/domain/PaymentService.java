package com.tomato.payment.domain;

import com.tomato.common.*;
import com.tomato.common.id.RefundId;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.OrdersApi;
import java.util.UUID;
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
                amountPaise == Money.paise(order.total(), "total"),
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
    public PaymentReport status(UUID orderId, Actor reader) {
        var order = orders.view(orderId);
        reader.order(order.parties());
        var paid = payments.findById(orderId).stream()
                .map(payment -> new PaymentReport.Paid(Money.rupees(payment.amountPaise), "INR", payment.createdAt))
                .toList();
        var returned = refunds.findById(orderId).stream()
                .map(refund ->
                        new PaymentReport.Refunded(RefundId.of(refund.refundId), refund.status, refund.updatedAt))
                .toList();
        return new PaymentReport(order.id(), order.payment_status(), order.refund_status(), paid, returned);
    }
}
