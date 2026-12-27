package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Frees the slots of riders. */
@Component
class RiderSlots {
    private final RiderRepository riders;
    private final OfferRepository offers;
    private final AssignmentRepository assignments;
    private final OrderRepository orders;
    private final OrderJournal journal;

    RiderSlots(
            RiderRepository riders,
            OfferRepository offers,
            AssignmentRepository assignments,
            OrderRepository orders,
            OrderJournal journal) {
        this.riders = riders;
        this.offers = offers;
        this.assignments = assignments;
        this.orders = orders;
        this.journal = journal;
    }

    Rider lock(UUID riderId) {
        return riders.findLockedById(riderId).orElseThrow(ApiException::notFound);
    }

    /** Closes an open offer and looks for another rider. */
    void finishOffer(UUID offerId, OfferStatus status) {
        var offer = offers.findLockedById(offerId).orElseThrow(ApiException::notFound);
        if (offer.status != OfferStatus.PENDING) return;
        lock(offer.riderId).releaseReservedSlot();
        offer.finish(status, Times.now());
        var order = orders.findById(offer.orderId).orElseThrow(ApiException::notFound);
        if (order.awaitsRider()) journal.queueDispatch(order);
    }

    void endAssignment(Order order, AssignmentStatus status) {
        lock(order.riderId).finishOrder();
        assignments
                .findByOrderIdAndStatus(order.id, AssignmentStatus.ACTIVE)
                .ifPresent(assignment -> assignment.finish(status, Times.now()));
    }
}
