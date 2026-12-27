package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.RefundDue;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/** Moves orders from one status to the next. */
@Service
public class OrderService {
    private final OrderLock lock;
    private final OrderJournal journal;
    private final RiderSlots slots;
    private final OfferRepository offers;
    private final ApplicationEventPublisher announcer;

    OrderService(
            OrderLock lock,
            OrderJournal journal,
            RiderSlots slots,
            OfferRepository offers,
            ApplicationEventPublisher announcer) {
        this.lock = lock;
        this.journal = journal;
        this.slots = slots;
        this.offers = offers;
        this.announcer = announcer;
    }

    public Map<String, Object> changeStatus(String orderId, String status, String reason, Actor actor) {
        var next = parse(status);
        return lock.locked(Json.id(orderId), order -> {
            actor.order(order.parties());
            authorize(actor, order, next);
            ApiException.require(!order.is(next), 409, "ILLEGAL_TRANSITION", "The order is already " + next + ".");
            requireLegal(order, next);
            apply(order, next);
            order.status = next;
            journal.changed(order, actor.id(), reason);
            return OrderMapper.toView(order);
        });
    }

    private static OrderStatus parse(String status) {
        try {
            return OrderStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid(
                    "status", "INVALID_INPUT", "status must be one of " + Arrays.toString(OrderStatus.values()) + ".");
        }
    }

    private static void authorize(Actor actor, Order order, OrderStatus next) {
        switch (next) {
            case PLACED -> throw ApiException.conflict("ILLEGAL_TRANSITION", "An order is placed only once.");
            case ACCEPTED, READY -> actor.require("restaurant");
            case PICKED_UP, DELIVERED -> {
                actor.require("rider");
                ApiException.require(
                        actor.id().equals(Json.str(order.riderId)),
                        403,
                        "FORBIDDEN",
                        "Only the assigned rider may update this order.");
            }
            case CANCELLED -> {
                actor.require("customer", "restaurant", "admin");
                boolean tooLate =
                        actor.is("restaurant") && !order.is(OrderStatus.PLACED) && !order.is(OrderStatus.CANCELLED);
                ApiException.require(
                        !tooLate, 409, "ILLEGAL_TRANSITION", "Restaurant rejection is allowed before acceptance only.");
            }
        }
    }

    private static void requireLegal(Order order, OrderStatus next) {
        if (order.status.canMoveTo(next)) return;
        if (next == OrderStatus.CANCELLED)
            throw ApiException.conflict("CANCELLATION_CUTOFF_REACHED", "Food is packed. Contact customer care.");
        throw ApiException.conflict("ILLEGAL_TRANSITION", "Transition is not legal from " + order.status + ".");
    }

    private void apply(Order order, OrderStatus next) {
        var now = Times.now();
        switch (next) {
            case ACCEPTED -> {
                ApiException.require(order.isPaid(), 409, "PAYMENT_NOT_CONFIRMED", "Verified payment is required.");
                order.acceptedAt = now;
            }
            case READY -> {
                order.readyAt = now;
                journal.queueDispatch(order);
            }
            case PICKED_UP -> {
                ApiException.require(order.riderId != null, 409, "NOT_ASSIGNED", "An accepted assignment is required.");
                slots.lock(order.riderId).routeStarted = true;
                offers.pendingWith(order.riderId).forEach(offer -> slots.finishOffer(offer, OfferStatus.REVOKED));
                order.pickedUpAt = now;
            }
            case DELIVERED -> {
                slots.endAssignment(order, AssignmentStatus.DELIVERED);
                order.deliveredAt = now;
            }
            case CANCELLED -> {
                order.cancelledAt = now;
                if (order.isPaid()) {
                    order.refundStatus = RefundStatus.PENDING;
                    announcer.publishEvent(new RefundDue(order.id));
                }
            }
            case PLACED -> throw new IllegalStateException("No order moves back to PLACED.");
        }
    }

    /** Takes an order back from its rider and dispatches it again. */
    public Map<String, Object> reassign(String orderId, String reason, Actor admin) {
        admin.require("admin");
        return lock.locked(Json.id(orderId), order -> {
            ApiException.require(
                    order.is(OrderStatus.READY), 409, "ILLEGAL_TRANSITION", "Only a READY order can be reassigned.");
            if (order.riderId != null) slots.endAssignment(order, AssignmentStatus.REVOKED);
            offers.pendingFor(order.id).forEach(offer -> slots.finishOffer(offer, OfferStatus.REVOKED));
            order.riderId = null;
            journal.changed(order, admin.id(), reason);
            journal.queueDispatch(order);
            return OrderMapper.toView(order);
        });
    }
}
