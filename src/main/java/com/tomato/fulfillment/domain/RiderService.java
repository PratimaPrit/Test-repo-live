package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class RiderService {
    private final RiderRepository riders;
    private final OfferRepository offers;
    private final AssignmentRepository assignments;

    RiderService(RiderRepository riders, OfferRepository offers, AssignmentRepository assignments) {
        this.riders = riders;
        this.offers = offers;
        this.assignments = assignments;
    }

    public void add(UUID id, int capacity, boolean evaluation) {
        riders.save(new Rider(id, capacity, evaluation));
    }

    /** Lists the open offers of the rider. */
    public Map<String, Object> openOffers(String riderId, Actor rider) {
        rider.require("rider");
        rider.self(riderId);
        var open = offers.openFor(Json.id(riderId), rider.evaluation()).stream()
                .map(offer -> Json.map("offer_id", offer.getOfferId(), "order_id", offer.getOrderId()))
                .toList();
        return Json.map("offers", open);
    }

    /** Counts the orders and offers of the rider. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> workload(String riderId, Actor actor) {
        actor.require("rider");
        actor.self(riderId);
        var rider = riders.findById(Json.id(riderId)).orElseThrow(ApiException::notFound);
        return Json.map(
                "capacity", rider.capacity,
                "reserved", rider.reserved,
                "assigned", rider.assigned,
                "pending_offers", offers.countByRiderIdAndStatus(rider.id, OfferStatus.PENDING),
                "active_assignments", assignments.countByRiderIdAndStatus(rider.id, AssignmentStatus.ACTIVE));
    }
}
