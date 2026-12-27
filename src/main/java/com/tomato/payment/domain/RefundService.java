package com.tomato.payment.domain;

import com.tomato.common.ApiException;
import com.tomato.fulfillment.OrdersApi;
import com.tomato.fulfillment.RefundDue;
import java.util.UUID;
import org.slf4j.*;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Refunds cancelled orders. */
@Service
class RefundService {
    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    private final RefundRepository refunds;
    private final PaymentRepository payments;
    private final OrdersApi orders;
    private final TransactionTemplate transaction;

    RefundService(
            RefundRepository refunds,
            PaymentRepository payments,
            OrdersApi orders,
            PlatformTransactionManager transactionManager) {
        this.refunds = refunds;
        this.payments = payments;
        this.orders = orders;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Opens the refund of an order. */
    @EventListener
    void open(RefundDue due) {
        var payment = payments.findById(due.orderId()).orElseThrow(ApiException::notFound);
        if (!refunds.existsById(payment.orderId)) refunds.save(new Refund(payment));
    }

    /** Pays the open refunds. One that fails is tried again in the next round and doesn't hold up the others. */
    void payPending() {
        for (var orderId : refunds.pendingOrders()) {
            try {
                transaction.executeWithoutResult(status -> pay(orderId));
            } catch (RuntimeException e) {
                log.warn("Refund of order {} deferred", orderId, e);
            }
        }
    }

    private void pay(UUID orderId) {
        orders.hold(orderId);
        var refund = refunds.findById(orderId).orElseThrow(ApiException::notFound);
        if (refund.status == RefundStatus.SUCCEEDED) return;
        refund.succeed();
        orders.refunded(orderId);
    }
}
