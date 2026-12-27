package com.tomato.support.domain;

import com.tomato.common.*;
import com.tomato.common.id.OrderId;
import com.tomato.common.security.*;
import com.tomato.fulfillment.*;
import com.tomato.support.domain.Facts.*;
import org.springframework.stereotype.Component;

/** The lookups the AI model may use. */
@Component
class OrderTools {
    private final OrdersApi orders;
    private final ToolAuditRepository audits;

    OrderTools(OrdersApi orders, ToolAuditRepository audits) {
        this.orders = orders;
        this.audits = audits;
    }

    /** Runs the lookup a model asked for. */
    Record execute(OrderTool tool, OrderId id, Actor actor) {
        return switch (tool) {
            case GET_ORDER -> order(id, actor);
            case GET_TRACKING -> tracking(id, actor);
            case GET_DELAY_EVIDENCE -> delays(id, actor);
        };
    }

    OrderFacts order(OrderId id, Actor actor) {
        return OrderFacts.of(open(OrderTool.GET_ORDER, id, actor));
    }

    private TrackingFacts tracking(OrderId id, Actor actor) {
        open(OrderTool.GET_TRACKING, id, actor);
        return TrackingFacts.of(orders.tracking(id.uuid()));
    }

    private DelayReport delays(OrderId id, Actor actor) {
        open(OrderTool.GET_DELAY_EVIDENCE, id, actor);
        return orders.delays(id.uuid());
    }

    /** Reads the order if the actor may see it, and records the lookup. */
    private OrderView open(OrderTool tool, OrderId id, Actor actor) {
        actor.require(Role.CUSTOMER, Role.ADMIN);
        var order = orders.view(id.uuid());
        actor.order(order.parties());
        audits.save(new ToolAudit(actor.id(), id.uuid(), tool.code(), order.version()));
        return order;
    }

    /** The order a customer means when the question names none. */
    OrderId latestOrder(Actor actor) {
        if (!actor.is(Role.CUSTOMER)) throw ApiException.invalid("order_id", "INVALID_INPUT", "order_id is required.");
        return orders.latestOf(actor.id())
                .map(OrderId::of)
                .orElseThrow(() -> new ApiException(404, "NOT_FOUND", "You have no orders yet."));
    }

    Facts facts(OrderId id, Actor actor) {
        for (int i = 0; i < 3; i++) {
            var facts = new Facts(order(id, actor), tracking(id, actor), delays(id, actor));
            if (facts.consistent()) return facts;
        }
        throw new ApiException(503, "ORDER_UPDATING", "Order is changing; please retry for a consistent answer.");
    }
}
