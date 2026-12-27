package com.tomato.identity.domain;

import com.tomato.common.*;
import com.tomato.common.id.*;
import com.tomato.common.security.*;
import com.tomato.fulfillment.OrdersApi;
import com.tomato.identity.domain.TestActors.*;
import com.tomato.location.*;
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
    public TestActors create(TestActorsRequest request) {
        ApiException.require(enabled, 404, "NOT_FOUND", "Endpoint not found.");
        var near = Checks.valid(request).near();
        return new TestActors(
                many(request.riders(), i -> rider(near, i, request.rider_capacity())),
                many(request.restaurants(), i -> restaurant(near, i)),
                many(request.customers(), i -> customer()));
    }

    private static <T> List<T> many(int count, IntFunction<T> create) {
        return IntStream.range(0, count).mapToObj(create).toList();
    }

    private static double north(int i) {
        return i % 10 * 0.0001;
    }

    private static double east(int i) {
        return i / 10 % 10 * 0.0001;
    }

    private TestRider rider(TestActorsRequest.Center near, int i, int capacity) {
        UUID id = account(Role.RIDER);
        orders.addRider(id, capacity, true);
        locations.save(id, true, Ping.at(near.lat() + north(i), near.lng() + east(i)));
        return new TestRider(RiderId.of(id), token(id, Role.RIDER), capacity);
    }

    private TestRestaurant restaurant(TestActorsRequest.Center near, int i) {
        UUID id = account(Role.RESTAURANT);
        orders.addRestaurant(id, near.lat() + north(i), near.lng() + east(i), true);
        return new TestRestaurant(RestaurantId.of(id), token(id, Role.RESTAURANT));
    }

    private TestCustomer customer() {
        UUID id = account(Role.CUSTOMER);
        return new TestCustomer(CustomerId.of(id), token(id, Role.CUSTOMER));
    }

    private UUID account(Role role) {
        return accounts.save(Account.forTests(role)).id;
    }

    private String token(UUID id, Role role) {
        return tokens.issue(id, role, true, TOKEN_SECONDS);
    }
}
