package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.id.MenuItemId;
import com.tomato.common.security.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Restaurants and their menus. */
@Service
public class RestaurantService {
    private final RestaurantRepository restaurants;
    private final MenuItemRepository menuItems;

    RestaurantService(RestaurantRepository restaurants, MenuItemRepository menuItems) {
        this.restaurants = restaurants;
        this.menuItems = menuItems;
    }

    /** Adds a restaurant. */
    @Transactional
    public void add(UUID id, double lat, double lng, boolean evaluation) {
        restaurants.save(new Restaurant(id, lat, lng, evaluation));
        if (evaluation) menuItems.save(new MenuItem(id, "Evaluation meal", 12500));
    }

    public List<MenuItemView> menu(UUID restaurantId, Actor reader) {
        var restaurant = restaurants.findById(restaurantId).orElseThrow(ApiException::notFound);
        ApiException.require(reader.sees(restaurant.evaluation), 404, "NOT_FOUND", "Restaurant not found.");
        return menuItems.findByRestaurantIdOrderById(restaurantId).stream()
                .map(MenuItemView::of)
                .toList();
    }

    public MenuItemId addItem(UUID restaurantId, NewMenuItem dish, Actor actor) {
        requireOwner(restaurantId, actor);
        Checks.valid(dish);
        var item = new MenuItem(restaurantId, dish.name(), Money.paise(dish.price(), "price"));
        return MenuItemId.of(menuItems.save(item).id);
    }

    @Transactional
    public void changeItem(UUID restaurantId, UUID itemId, MenuItemChange change, Actor actor) {
        requireOwner(restaurantId, actor);
        var item = menuItems.findByIdAndRestaurantId(itemId, restaurantId).orElseThrow(ApiException::notFound);
        Checks.valid(change);
        if (change.name() != null) {
            ApiException.require(!change.name().isBlank(), 400, "INVALID_INPUT", "Menu name is required.");
            item.name = change.name();
        }
        if (change.price() != null) item.pricePaise = Money.paise(change.price(), "price");
        if (change.available() != null) item.available = change.available();
    }

    private static void requireOwner(UUID restaurantId, Actor actor) {
        actor.require(Role.RESTAURANT, Role.ADMIN);
        actor.self(restaurantId);
    }
}
