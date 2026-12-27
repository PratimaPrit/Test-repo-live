package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.persistence.AdvisoryLock;
import com.tomato.common.security.Actor;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Takes new orders. */
@Service
public class OrderPlacementService {
    private static final long KEY_SCOPE = 0;
    private static final long HIGHEST_TOTAL = 10_000_000;
    private final OrderRepository orders;
    private final RestaurantRepository restaurants;
    private final MenuItemRepository menuItems;
    private final IdempotentRequestRepository requests;
    private final OrderJournal journal;
    private final EntityManager entities;

    OrderPlacementService(
            OrderRepository orders,
            RestaurantRepository restaurants,
            MenuItemRepository menuItems,
            IdempotentRequestRepository requests,
            OrderJournal journal,
            EntityManager entities) {
        this.orders = orders;
        this.restaurants = restaurants;
        this.menuItems = menuItems;
        this.requests = requests;
        this.journal = journal;
        this.entities = entities;
    }

    public record Placed(Map<String, Object> order, boolean replay) {}

    @Transactional
    public Placed place(Actor customer, String idempotencyKey, Map<String, Object> body) {
        customer.require("customer");
        ApiException.require(
                !idempotencyKey.isBlank() && idempotencyKey.length() <= 128,
                400,
                "IDEMPOTENCY_KEY_REQUIRED",
                "Idempotency-Key must contain 1 to 128 characters.");
        var key = new IdempotentRequest.Key(Json.id(customer.id()), idempotencyKey);
        String fingerprint = fingerprint(body);
        AdvisoryLock.hold(entities, KEY_SCOPE, customer.id() + ":" + idempotencyKey);
        var earlier = requests.findById(key);
        if (earlier.isPresent()) {
            ApiException.require(
                    fingerprint.equals(earlier.get().fingerprint),
                    409,
                    "IDEMPOTENCY_CONFLICT",
                    "Key was used with different content.");
            return new Placed(earlier.get().response, true);
        }
        var order = orders.save(newOrder(customer, body));
        journal.changed(order, customer.id(), "CREATED");
        var view = OrderMapper.toView(order);
        entities.persist(new IdempotentRequest(key, fingerprint, order.id, view));
        return new Placed(view, false);
    }

    private Order newOrder(Actor customer, Map<String, Object> body) {
        var restaurant = restaurants
                .findById(UUID.fromString(Json.id(body, "restaurant_id")))
                .orElseThrow(ApiException::notFound);
        ApiException.require(
                customer.evaluation() == restaurant.evaluation,
                403,
                "SCOPE_MISMATCH",
                "Restaurant belongs to another environment.");
        var location = Json.object(body, "delivery_location");
        var order = new Order(Json.id(customer.id()), restaurant, Times.now());
        order.deliveryLat = Json.number(location, "lat", -90, 90);
        order.deliveryLng = Json.number(location, "lng", -180, 180);
        if (!order.evaluation) Json.text(body, "delivery_address");
        order.deliveryAddress = Json.nullableText(body, "delivery_address", 500);
        order.notes = Json.nullableText(body, "notes", 500);
        fillCart(order, body);
        return order;
    }

    /** Works out the items and the total. */
    private void fillCart(Order order, Map<String, Object> body) {
        var items = new ArrayList<Map<String, Object>>();
        boolean unpriced = false;
        long total = 0;
        if (body.get("items") instanceof List<?> requested) {
            ApiException.require(
                    !requested.isEmpty() && requested.size() <= 50,
                    400,
                    "INVALID_CART",
                    "Cart must have 1 to 50 items.");
            for (Object entry : requested) {
                if (!(entry instanceof Map<?, ?>))
                    throw ApiException.invalid("items", "INVALID_CART", "Every entry in items must be an object.");
                var item = Json.object(entry);
                int quantity = Json.integer(item, item.containsKey("qty") ? "qty" : "quantity", 1, 1, 20);
                if (order.evaluation && item.get("menu_item_id") == null) {
                    Long price = item.get("price") == null ? null : Money.paise(item, "price");
                    if (price == null) unpriced = true;
                    else total = Math.addExact(total, price * quantity);
                    Json.text(item, "name");
                    items.add(line(null, Json.optionalText(item, "name", "", 200), quantity, price));
                    continue;
                }
                String id = Json.id(item, "menu_item_id");
                var menuItem = menuItems
                        .findByIdAndRestaurantId(UUID.fromString(id), order.restaurantId)
                        .filter(found -> found.available)
                        .orElseThrow(ApiException::notFound);
                total = Math.addExact(total, menuItem.pricePaise * quantity);
                items.add(line(id, menuItem.name, quantity, menuItem.pricePaise));
            }
            if (unpriced) total = Money.paise(body, "total");
            else if (body.containsKey("total"))
                ApiException.require(
                        order.evaluation && Money.paise(body, "total") == total,
                        400,
                        "TOTAL_MISMATCH",
                        "Total must match the prices of the items.");
        } else {
            ApiException.require(order.evaluation, 400, "INVALID_CART", "Live orders require catalog items.");
            total = Money.paise(body, "total");
        }
        ApiException.require(
                total > 0 && total <= HIGHEST_TOTAL, 400, "INVALID_AMOUNT", "Cart total is outside the allowed range.");
        order.totalPaise = total;
        order.cart = Json.map("items", items);
    }

    private static Map<String, Object> line(String menuItemId, String name, int quantity, Long pricePaise) {
        return Json.map(
                "menu_item_id",
                menuItemId,
                "name",
                name,
                "quantity",
                quantity,
                "unit_price",
                pricePaise == null ? null : Money.rupees(pricePaise));
    }

    /** Makes a hash of the request. */
    private static String fingerprint(Map<String, Object> body) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(Json.write(canonical(body)).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            var sorted = new TreeMap<String, Object>();
            map.forEach((key, entry) -> sorted.put(key.toString(), canonical(entry)));
            return sorted;
        }
        if (value instanceof List<?> list)
            return list.stream().map(OrderPlacementService::canonical).toList();
        if (value instanceof Number number) return new BigDecimal(number.toString()).stripTrailingZeros();
        return value;
    }
}
