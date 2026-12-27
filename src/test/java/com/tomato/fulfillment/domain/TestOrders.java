package com.tomato.fulfillment.domain;

import com.tomato.common.Point;
import com.tomato.common.id.*;
import com.tomato.common.security.*;
import com.tomato.common.security.Role;
import com.tomato.fulfillment.*;
import com.tomato.location.FakeLocations;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;

/** The fulfillment module for tests. */
@TestConfiguration
@Import({
    OrdersApi.class,
    OrderPlacementService.class,
    OrderService.class,
    OrderPaymentService.class,
    OrderQueryService.class,
    RiderService.class,
    RestaurantService.class,
    OrderLock.class,
    OrderJournal.class,
    RiderSlots.class
})
public class TestOrders {
    @Autowired
    private OrdersApi api;

    @Autowired
    private OrderPlacementService placementService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private RestaurantRepository restaurants;

    @Autowired
    private MenuItemRepository menuItems;

    @Bean
    static FakeLocations locations() {
        return new FakeLocations();
    }

    @Bean
    static FakeTraffic traffic() {
        return new FakeTraffic();
    }

    public UUID placed(boolean evaluation) {
        UUID restaurant = UUID.randomUUID();
        api.addRestaurant(restaurant, 0, 0, evaluation);
        if (!evaluation) menuItems.save(new MenuItem(restaurant, "Dosa", 12500));
        UUID item = menuItems.findByRestaurantIdOrderById(restaurant).getFirst().id;
        var body = new CreateOrder(
                RestaurantId.of(restaurant),
                List.of(new CartItem(MenuItemId.of(item), null, null, null)),
                null,
                new Point(0d, .001d),
                "12 MG Road",
                null);
        var customer = new Actor(UUID.randomUUID(), Role.CUSTOMER, evaluation, null);
        return placementService
                .place(customer, UUID.randomUUID().toString(), body)
                .order()
                .id()
                .uuid();
    }

    public void cancel(UUID order) {
        orderService.changeStatus(
                order, OrderStatus.CANCELLED, "test", new Actor(UUID.randomUUID(), Role.ADMIN, false, null));
    }

    public boolean hasRestaurant(UUID id) {
        return restaurants.existsById(id);
    }
}
