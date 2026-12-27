package com.tomato.identity.domain;

import com.tomato.common.id.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(name = "EvalActors")
public record TestActors(List<TestRider> riders, List<TestRestaurant> restaurants, List<TestCustomer> customers) {
    public record TestRider(RiderId id, String token, int capacity) {}

    public record TestRestaurant(RestaurantId id, String token) {}

    public record TestCustomer(CustomerId id, String token) {}
}
