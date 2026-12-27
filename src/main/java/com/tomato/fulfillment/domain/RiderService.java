package com.tomato.fulfillment.domain;

import com.tomato.common.ApiException;
import com.tomato.common.security.*;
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
    public List<OpenOffer> openOffers(UUID riderId, Actor rider) {
        rider.require(Role.RIDER);
        rider.self(riderId);
        return offers.openFor(riderId, rider.evaluation());
    }

    /** Counts the orders and offers of the rider. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Workload workload(UUID riderId, Actor actor) {
        actor.require(Role.RIDER);
        actor.self(riderId);
        var rider = riders.findById(riderId).orElseThrow(ApiException::notFound);
        return new Workload(
                rider.capacity,
                rider.reserved,
                rider.assigned,
                offers.countByRiderIdAndStatus(rider.id, OfferStatus.PENDING),
                assignments.countByRiderIdAndStatus(rider.id, AssignmentStatus.ACTIVE));
    }
}
