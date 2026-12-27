package com.tomato.fulfillment.domain;

import com.tomato.common.ApiException;
import com.tomato.common.persistence.AdvisoryLock;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Locks an order while it changes. */
@Component
class OrderLock {
    private static final long RESTAURANT_SCOPE = 1;
    private final OrderRepository orders;
    private final EntityManager entities;
    private final TransactionTemplate transaction;

    OrderLock(OrderRepository orders, EntityManager entities, PlatformTransactionManager transactionManager) {
        this.orders = orders;
        this.entities = entities;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Runs the work while the order is locked. For changes that leave the riders alone. */
    <T> T locked(UUID orderId, Function<Order, T> work) {
        return transaction.execute(status -> work.apply(lock(orderId)));
    }

    /**
     * Runs the work while the restaurant and the order are locked. For everything that changes a rider's trip, because
     * a trip holds several orders of one restaurant.
     */
    <T> T lockedWithTrip(UUID orderId, Function<Order, T> work) {
        UUID restaurantId = orders.restaurantOf(orderId).orElseThrow(ApiException::notFound);
        return transaction.execute(status -> {
            AdvisoryLock.hold(entities, RESTAURANT_SCOPE, restaurantId.toString());
            return work.apply(lock(orderId));
        });
    }

    private Order lock(UUID orderId) {
        return orders.findLockedById(orderId).orElseThrow(ApiException::notFound);
    }
}
