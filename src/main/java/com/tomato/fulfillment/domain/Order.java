package com.tomato.fulfillment.domain;

import com.tomato.common.Json;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.hibernate.annotations.*;
import org.hibernate.type.SqlTypes;

/** A food order. */
@Entity
@Table(name = "orders", schema = "fulfillment")
@DynamicUpdate
class Order {
    private static final Duration PROMISE = Duration.ofMinutes(40);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Column(nullable = false)
    UUID customerId;

    @Column(nullable = false)
    UUID restaurantId;

    UUID riderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    OrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    PaymentStatus paymentStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    RefundStatus refundStatus;

    long totalPaise;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(updatable = false, nullable = false)
    Map<String, Object> cart;

    double pickupLat;
    double pickupLng;
    double deliveryLat;
    double deliveryLng;
    String deliveryAddress;
    String notes;
    boolean evaluation;
    long version;

    /** The place of this order on the route. */
    int routePosition;

    @Column(nullable = false)
    Instant promisedDeliveryAt;

    /** The delivery time expected when the rider got the offer. */
    Instant etaCommitment;

    Instant nextDispatchAt;
    Integer latestSearchCount;
    Instant latestSearchAt;

    @Column(nullable = false, updatable = false)
    Instant createdAt;

    @Column(nullable = false)
    Instant updatedAt;

    Instant paidAt;
    Instant acceptedAt;
    Instant readyAt;
    Instant pickedUpAt;
    Instant deliveredAt;
    Instant cancelledAt;

    protected Order() {}

    /** Creates a new order. */
    Order(UUID customerId, Restaurant restaurant, Instant now) {
        this.customerId = customerId;
        this.restaurantId = restaurant.id;
        this.pickupLat = restaurant.lat;
        this.pickupLng = restaurant.lng;
        this.evaluation = restaurant.evaluation;
        this.status = OrderStatus.PLACED;
        this.paymentStatus = PaymentStatus.PENDING;
        this.refundStatus = RefundStatus.NOT_REQUIRED;
        this.version = 1;
        this.routePosition = 0;
        this.createdAt = now;
        this.updatedAt = now;
        this.promisedDeliveryAt = now.plus(PROMISE);
    }

    boolean is(OrderStatus status) {
        return this.status == status;
    }

    boolean isPaid() {
        return paymentStatus == PaymentStatus.SUCCEEDED;
    }

    boolean awaitsRider() {
        return is(OrderStatus.READY) && riderId == null;
    }

    /** Who may see the order. */
    Map<String, Object> parties() {
        return Json.map(
                "customer_id",
                customerId,
                "restaurant_id",
                restaurantId,
                "rider_id",
                riderId,
                "evaluation",
                evaluation);
    }
}
