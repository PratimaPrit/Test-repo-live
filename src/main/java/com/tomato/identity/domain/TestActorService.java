package com.tomato.identity.domain;

import com.tomato.common.*;
import com.tomato.common.security.Tokens;
import com.tomato.fulfillment.OrdersApi;
import com.tomato.location.RiderLocations;
import java.util.*;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Creates test actors with tokens. */
@Service
public class TestActorService {
    private static final int TOKEN_SECONDS = 7200;
    private final AccountRepository accounts;
    private final Tokens tokens;
    private final OrdersApi orders;
    private final RiderLocations locations;
    private final boolean enabled;

    TestActorService(
            AccountRepository accounts,
            Tokens tokens,
            OrdersApi orders,
            RiderLocations locations,
            @Value("${ENABLE_EVAL_HOOKS:false}") boolean enabled) {
        this.accounts = accounts;
        this.tokens = tokens;
        this.orders = orders;
        this.locations = locations;
        this.enabled = enabled;
    }

    /** Creates the actors around a point. */
    public Map<String, Object> create(Map<String, Object> body) {
        ApiException.require(enabled, 404, "NOT_FOUND", "Endpoint not found.");
        var near = Json.object(body, "near");
        double lat = Json.number(near, "lat", -84.9, 84.9);
        double lng = Json.number(near, "lng", -179, 179);
        int capacity = Json.integer(body, "rider_capacity", 2, 1, 10);
        return Json.map(
                "riders", many(body, "riders", i -> rider(lat + north(i), lng + east(i), capacity)),
                "restaurants", many(body, "restaurants", i -> restaurant(lat + north(i), lng + east(i))),
                "customers", many(body, "customers", i -> actor(Role.CUSTOMER)));
    }

    private static List<Map<String, Object>> many(
            Map<String, Object> body, String key, IntFunction<Map<String, Object>> create) {
        return IntStream.range(0, Json.integer(body, key, 0, 0, 1000))
                .mapToObj(create)
                .toList();
    }

    private static double north(int i) {
        return i % 10 * 0.0001;
    }

    private static double east(int i) {
        return i / 10 % 10 * 0.0001;
    }

    private Map<String, Object> rider(double lat, double lng, int capacity) {
        var rider = actor(Role.RIDER);
        String id = (String) rider.get("id");
        orders.addRider(UUID.fromString(id), capacity, true);
        locations.save(id, true, Json.map("lat", lat, "lng", lng));
        rider.put("capacity", capacity);
        return rider;
    }

    private Map<String, Object> restaurant(double lat, double lng) {
        var restaurant = actor(Role.RESTAURANT);
        orders.addRestaurant(UUID.fromString((String) restaurant.get("id")), lat, lng, true);
        return restaurant;
    }

    private Map<String, Object> actor(Role role) {
        String id = accounts.save(Account.forTests(role)).id.toString();
        return Json.map("id", id, "token", tokens.issue(id, role.code(), true, TOKEN_SECONDS));
    }
}
