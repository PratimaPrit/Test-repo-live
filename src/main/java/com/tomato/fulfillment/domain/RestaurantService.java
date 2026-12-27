package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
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

    public Map<String, Object> menu(String restaurantId, Actor reader) {
        var restaurant = restaurants.findById(Json.id(restaurantId)).orElseThrow(ApiException::notFound);
        ApiException.require(reader.sees(restaurant.evaluation), 404, "NOT_FOUND", "Restaurant not found.");
        var items = menuItems.findByRestaurantIdOrderById(restaurant.id).stream()
                .map(item -> Json.map(
                        "id",
                        item.id,
                        "name",
                        item.name,
                        "price",
                        Money.rupees(item.pricePaise),
                        "currency",
                        "INR",
                        "available",
                        item.available))
                .toList();
        return Json.map("items", items);
    }

    public Map<String, Object> addItem(String restaurantId, Map<String, Object> body, Actor actor) {
        requireOwner(restaurantId, actor);
        Json.text(body, "name");
        var item = new MenuItem(Json.id(restaurantId), itemName(body, null), Money.paise(body, "price"));
        return Json.map("id", menuItems.save(item).id);
    }

    @Transactional
    public Map<String, Object> changeItem(String restaurantId, String itemId, Map<String, Object> body, Actor actor) {
        requireOwner(restaurantId, actor);
        var item = menuItems
                .findByIdAndRestaurantId(Json.id(itemId), Json.id(restaurantId))
                .orElseThrow(ApiException::notFound);
        item.name = itemName(body, item.name);
        if (body.containsKey("price")) item.pricePaise = Money.paise(body, "price");
        item.available = Json.bool(body, "available", item.available);
        return Json.map("id", itemId);
    }

    private static void requireOwner(String restaurantId, Actor actor) {
        actor.require("restaurant", "admin");
        actor.self(restaurantId);
    }

    private static String itemName(Map<String, Object> body, String current) {
        String name = Json.optionalText(body, "name", current, 200);
        ApiException.require(!name.isBlank(), 400, "INVALID_INPUT", "Menu name is required.");
        return name;
    }
}
