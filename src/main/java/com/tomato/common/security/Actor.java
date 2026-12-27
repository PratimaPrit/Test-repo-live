package com.tomato.common.security;

import com.tomato.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;

public record Actor(UUID id, Role role, boolean evaluation, String token) {
    public static Actor from(HttpServletRequest r) {
        Actor a = (Actor) r.getAttribute("actor");
        if (a == null) throw new ApiException(401, "UNAUTHORIZED", "Authentication required.");
        return a;
    }

    public boolean is(Role value) {
        return role == value;
    }

    public void require(Role... roles) {
        ApiException.require(
                Arrays.asList(roles).contains(role), 403, "FORBIDDEN", "This role cannot perform the operation.");
    }

    public void self(UUID actorId) {
        ApiException.require(
                id.equals(actorId) || is(Role.ADMIN), 403, "FORBIDDEN", "Actor does not own this resource.");
    }

    /** Whether the actor may see test data or real data. */
    public boolean sees(boolean evaluationData) {
        return is(Role.ADMIN) || evaluation == evaluationData;
    }

    /** Refuses anyone who may not see the order. */
    public void order(OrderParties order) {
        boolean allowed = switch (role) {
            case ADMIN -> true;
            case CUSTOMER -> id.equals(order.customerId());
            case RESTAURANT -> id.equals(order.restaurantId());
            case RIDER -> id.equals(order.riderId());
        };
        ApiException.require(allowed && sees(order.evaluation()), 404, "NOT_FOUND", "Order not found.");
    }
}
