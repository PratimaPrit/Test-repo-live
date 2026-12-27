package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.persistence.AdvisoryLock;
import com.tomato.common.security.*;
import com.tomato.fulfillment.OrderView;
import jakarta.persistence.EntityManager;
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

    public record Placed(OrderView order, boolean replay) {}

    @Transactional
    public Placed place(Actor customer, String idempotencyKey, CreateOrder request) {
        customer.require(Role.CUSTOMER);
        ApiException.require(
                !idempotencyKey.isBlank() && idempotencyKey.length() <= 128,
                400,
                "IDEMPOTENCY_KEY_REQUIRED",
                "Idempotency-Key must contain 1 to 128 characters.");
        Checks.valid(request);
        var key = new IdempotentRequest.Key(customer.id(), idempotencyKey);
        String fingerprint = fingerprint(request);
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
        var order = orders.save(newOrder(customer, request));
        journal.changed(order, customer.id().toString(), "CREATED");
        var view = OrderMapper.toView(order);
        entities.persist(new IdempotentRequest(key, fingerprint, order.id, view));
        return new Placed(view, false);
    }

    private Order newOrder(Actor customer, CreateOrder request) {
        var restaurant = restaurants.findById(request.restaurant_id().uuid()).orElseThrow(ApiException::notFound);
        ApiException.require(
                customer.evaluation() == restaurant.evaluation,
                403,
                "SCOPE_MISMATCH",
                "Restaurant belongs to another environment.");
        String address = request.delivery_address();
        if (!restaurant.evaluation && (address == null || address.isBlank()))
            throw ApiException.invalid("delivery_address", "INVALID_INPUT", "delivery_address is required.");
        var order = new Order(customer.id(), restaurant, Times.now());
        order.deliveryLat = request.delivery_location().lat();
        order.deliveryLng = request.delivery_location().lng();
        order.deliveryAddress = address;
        order.notes = request.notes();
        fillCart(order, request);
        return order;
    }

    /** Works out the items and the total. */
    private void fillCart(Order order, CreateOrder request) {
        var lines = new ArrayList<Cart.Line>();
        long total;
        if (request.items() == null) {
            ApiException.require(order.evaluation, 400, "INVALID_CART", "Live orders require catalog items.");
            total = Money.paise(request.total(), "total");
        } else {
            ApiException.require(
                    !request.items().isEmpty() && request.items().size() <= 50,
                    400,
                    "INVALID_CART",
                    "Cart must have 1 to 50 items.");
            for (var item : request.items()) lines.add(line(order, item));
            total = total(order, lines, request);
        }
        ApiException.require(
                total > 0 && total <= HIGHEST_TOTAL, 400, "INVALID_AMOUNT", "Cart total is outside the allowed range.");
        order.totalPaise = total;
        order.cart = new Cart(lines);
    }

    /** Takes the price from the menu. Only test orders may bring their own items. */
    private Cart.Line line(Order order, CartItem item) {
        if (order.evaluation && item.menu_item_id() == null) {
            var price = item.price() == null ? null : Money.rupees(Money.paise(item.price(), "price"));
            if (item.name() == null || item.name().isBlank())
                throw ApiException.invalid("name", "INVALID_INPUT", "name is required.");
            return new Cart.Line(null, item.name(), item.quantity(), price);
        }
        if (item.menu_item_id() == null)
            throw ApiException.invalid("menu_item_id", "INVALID_INPUT", "menu_item_id is required.");
        return menuItems
                .findByIdAndRestaurantId(item.menu_item_id().uuid(), order.restaurantId)
                .filter(found -> found.available)
                .map(found -> Cart.Line.of(found, item.quantity()))
                .orElseThrow(ApiException::notFound);
    }

    private static long total(Order order, List<Cart.Line> lines, CreateOrder request) {
        if (lines.stream().anyMatch(line -> line.unit_price() == null)) return Money.paise(request.total(), "total");
        long total = lines.stream()
                .mapToLong(line -> Money.paise(line.unit_price(), "price") * line.quantity())
                .sum();
        if (request.total() != null)
            ApiException.require(
                    order.evaluation && Money.paise(request.total(), "total") == total,
                    400,
                    "TOTAL_MISMATCH",
                    "Total must match the prices of the items.");
        return total;
    }

    /** Makes a hash of the request. */
    private static String fingerprint(CreateOrder request) {
        try {
            byte[] content = Json.write(request.canonical()).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
