package com.tomato.support.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.OrdersApi;
import java.util.*;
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

    Map<String, Object> execute(String tool, String id, Actor actor) {
        Json.id(id);
        actor.require("customer", "admin");
        var order = orders.view(id);
        actor.order(order);
        Map<String, Object> result = switch (tool) {
            case "get_order" ->
                Json.map(
                        "order_id",
                        id,
                        "status",
                        order.get("status"),
                        "payment_status",
                        order.get("payment_status"),
                        "refund_status",
                        order.get("refund_status"),
                        "rider_id",
                        order.get("rider_id"),
                        "version",
                        order.get("version"));
            case "get_tracking" -> {
                var tracking = orders.tracking(id);
                actor.order(tracking);
                yield Json.map(
                        "order_id",
                        id,
                        "status",
                        tracking.get("status"),
                        "eta_seconds",
                        tracking.get("eta_seconds"),
                        "eta_method",
                        tracking.get("eta_method"),
                        "promised_delivery_at",
                        tracking.get("promised_delivery_at"),
                        "rider_id",
                        tracking.get("rider_id"),
                        "rider",
                        tracking.get("rider"),
                        "as_of",
                        tracking.get("as_of"),
                        "version",
                        tracking.get("version"));
            }
            case "get_delay_evidence" -> orders.delays(id);
            default -> throw new ApiException(400, "INVALID_TOOL", "Unknown support tool.");
        };
        audits.save(new ToolAudit(Json.id(actor.id()), Json.id(id), tool, ((Number) order.get("version")).longValue()));
        return result;
    }

    /** The order a customer means when the question names none. */
    String latestOrder(Actor actor) {
        if (!actor.is("customer")) throw ApiException.invalid("order_id", "INVALID_INPUT", "order_id is required.");
        return orders.latestOf(Json.id(actor.id()))
                .orElseThrow(() -> new ApiException(404, "NOT_FOUND", "You have no orders yet."))
                .toString();
    }

    Map<String, Object> facts(String id, Actor actor) {
        for (int i = 0; i < 3; i++) {
            var order = execute("get_order", id, actor);
            var tracking = execute("get_tracking", id, actor);
            var delays = execute("get_delay_evidence", id, actor);
            if (Objects.equals(order.get("version"), tracking.get("version"))
                    && ((Number) order.get("version")).longValue()
                            == ((Number) delays.get("order_version")).longValue())
                return Json.map("order", order, "tracking", tracking, "delays", delays);
        }
        throw new ApiException(503, "ORDER_UPDATING", "Order is changing; please retry for a consistent answer.");
    }
}
