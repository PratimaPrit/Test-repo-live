package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.security.*;
import com.tomato.fulfillment.*;
import java.util.UUID;
import java.util.function.Function;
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

    public OrderView changeStatus(UUID orderId, OrderStatus next, String reason, Actor actor) {
        boolean changesTrip = next == OrderStatus.PICKED_UP || next == OrderStatus.DELIVERED;
        Function<Order, OrderView> change = order -> {
            actor.order(order.parties());
            authorize(actor, order, next);
            ApiException.require(!order.is(next), 409, "ILLEGAL_TRANSITION", "The order is already " + next + ".");
            requireLegal(order, next);
            apply(order, next);
            order.status = next;
            journal.changed(order, actor.id().toString(), reason);
            return OrderMapper.toView(order);
        };
        return changesTrip ? lock.lockedWithTrip(orderId, change) : lock.locked(orderId, change);
    }

    private static void authorize(Actor actor, Order order, OrderStatus next) {
        switch (next) {
            case PLACED -> throw ApiException.conflict("ILLEGAL_TRANSITION", "An order is placed only once.");
            case ACCEPTED, READY -> actor.require(Role.RESTAURANT);
            case PICKED_UP, DELIVERED -> {
                actor.require(Role.RIDER);
                ApiException.require(
                        actor.id().equals(order.riderId),
                        403,
                        "FORBIDDEN",
                        "Only the assigned rider may update this order.");
            }
            case CANCELLED -> {
                actor.require(Role.CUSTOMER, Role.RESTAURANT, Role.ADMIN);
                boolean tooLate =
                        actor.is(Role.RESTAURANT) && !order.is(OrderStatus.PLACED) && !order.is(OrderStatus.CANCELLED);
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
                slots.endDelivery(order);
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
}
