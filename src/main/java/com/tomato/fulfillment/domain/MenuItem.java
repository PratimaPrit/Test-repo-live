package com.tomato.fulfillment.domain;

import jakarta.persistence.*;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@Table(name = "menu_items", schema = "fulfillment")
@DynamicUpdate
class MenuItem {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Column(nullable = false)
    UUID restaurantId;

    @Column(nullable = false)
    String name;

    long pricePaise;
    boolean available;

    protected MenuItem() {}

    MenuItem(UUID restaurantId, String name, long pricePaise) {
        this.restaurantId = restaurantId;
        this.name = name;
        this.pricePaise = pricePaise;
        this.available = true;
    }
}
