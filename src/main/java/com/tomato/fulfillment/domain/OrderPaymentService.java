package com.tomato.fulfillment.domain;

import com.tomato.common.Times;
import com.tomato.fulfillment.RefundDue;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/** Records payments and refunds on orders. */
@Service
public class OrderPaymentService {
    private static final String ACTOR = "payment";
    private final OrderLock lock;
    private final OrderJournal journal;
    private final ApplicationEventPublisher announcer;

    OrderPaymentService(OrderLock lock, OrderJournal journal, ApplicationEventPublisher announcer) {
        this.lock = lock;
        this.journal = journal;
        this.announcer = announcer;
    }

    public Map<String, Object> hold(UUID orderId) {
        return lock.locked(orderId, OrderMapper::toView);
    }

    public void paid(UUID orderId) {
        lock.locked(orderId, order -> {
            if (order.isPaid()) return null;
            order.paymentStatus = PaymentStatus.SUCCEEDED;
            order.paidAt = Times.now();
            boolean cancelled = order.is(OrderStatus.CANCELLED);
            if (cancelled) order.refundStatus = RefundStatus.PENDING;
            journal.changed(order, ACTOR, "payment.succeeded");
            if (cancelled) announcer.publishEvent(new RefundDue(order.id));
            return null;
        });
    }

    public void refunded(UUID orderId) {
        lock.locked(orderId, order -> {
            order.refundStatus = RefundStatus.SUCCEEDED;
            journal.changed(order, ACTOR, "refund.updated");
            return null;
        });
    }
}
