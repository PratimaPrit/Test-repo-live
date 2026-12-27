package com.tomato.fulfillment.domain;

import jakarta.persistence.*;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;

/** A rider and the orders they hold. */
@Entity
@Table(name = "riders", schema = "fulfillment")
@DynamicUpdate
class Rider {
    @Id
    UUID id;

    int capacity;

    /** Slots held by open offers. */
    int reserved;

    /** Orders accepted and not yet delivered. */
    int assigned;

    /** The restaurant the current trip starts from. */
    UUID routeRestaurantId;

    boolean routeStarted;
    boolean evaluation;

    protected Rider() {}

    Rider(UUID id, int capacity, boolean evaluation) {
        this.id = id;
        this.capacity = capacity;
        this.reserved = 0;
        this.assigned = 0;
        this.routeStarted = false;
        this.evaluation = evaluation;
    }

    void reserveSlot(UUID restaurantId) {
        reserved++;
        routeRestaurantId = restaurantId;
    }

    void takeReservedOrder() {
        reserved--;
        assigned++;
    }

    void releaseReservedSlot() {
        reserved--;
        endTripIfEmpty();
    }

    void finishOrder() {
        assigned--;
        endTripIfEmpty();
    }

    private void endTripIfEmpty() {
        if (reserved + assigned > 0) return;
        routeRestaurantId = null;
        routeStarted = false;
    }
}
