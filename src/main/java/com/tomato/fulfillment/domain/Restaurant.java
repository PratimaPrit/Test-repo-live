package com.tomato.fulfillment.domain;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "restaurants", schema = "fulfillment")
class Restaurant {
    @Id
    UUID id;

    double lat;
    double lng;
    boolean evaluation;

    protected Restaurant() {}

    Restaurant(UUID id, double lat, double lng, boolean evaluation) {
        this.id = id;
        this.lat = lat;
        this.lng = lng;
        this.evaluation = evaluation;
    }
}
