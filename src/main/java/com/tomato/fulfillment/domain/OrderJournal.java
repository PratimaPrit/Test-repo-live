package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.fulfillment.OrdersApi;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Records changes of orders and saves the messages about them. */
@Component
class OrderJournal {
    static final String DISPATCH = "order.dispatch";
    private static final Duration DISPATCH_RETRY = Duration.ofSeconds(5);
    private final OrderEventRepository events;
    private final OutboxRepository outbox;

    OrderJournal(OrderEventRepository events, OutboxRepository outbox) {
        this.events = events;
        this.outbox = outbox;
    }

    void changed(Order order, String actorId, String reason) {
        order.version++;
        order.updatedAt = Times.now();
        events.save(new OrderEvent(order, actorId, reason));
        outbox.save(new OutboxMessage(
                OrdersApi.ORDER_CHANGED, order.id, Json.map("order_id", order.id, "version", order.version)));
    }

    /** Sends the order to the dispatch worker. */
    void queueDispatch(Order order) {
        order.nextDispatchAt = Times.now().plus(DISPATCH_RETRY);
        outbox.save(new OutboxMessage(DISPATCH, order.id, Json.map("order_id", order.id)));
    }
}
