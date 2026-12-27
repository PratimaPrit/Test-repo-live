package com.tomato.fulfillment.domain;

import com.tomato.common.Json;
import com.tomato.common.security.Actor;
import com.tomato.fulfillment.OrdersApi;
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
        var body = Json.map(
                "restaurant_id",
                restaurant.toString(),
                "items",
                List.of(Json.map("menu_item_id", item.toString())),
                "delivery_address",
                "12 MG Road",
                "delivery_location",
                Json.map("lat", 0d, "lng", .001d));
        var customer = new Actor(UUID.randomUUID().toString(), "customer", evaluation, null);
        return (UUID) placementService
                .place(customer, UUID.randomUUID().toString(), body)
                .order()
                .get("id");
    }

    public void cancel(UUID order) {
        orderService.changeStatus(
                order.toString(),
                "CANCELLED",
                "test",
                new Actor(UUID.randomUUID().toString(), "admin", false, null));
    }

    public boolean hasRestaurant(UUID id) {
        return restaurants.existsById(id);
    }
}
