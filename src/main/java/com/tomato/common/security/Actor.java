package com.tomato.common.security;

import com.tomato.common.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;

public record Actor(String id, String role, boolean evaluation, String token) {
    public static Actor from(HttpServletRequest r) {
        Actor a = (Actor) r.getAttribute("actor");
        if (a == null) throw new ApiException(401, "UNAUTHORIZED", "Authentication required.");
        return a;
    }

    public boolean is(String value) {
        return role.equals(value);
    }

    public void require(String... roles) {
        ApiException.require(
                Arrays.asList(roles).contains(role), 403, "FORBIDDEN", "This role cannot perform the operation.");
    }

    public void self(String actorId) {
        ApiException.require(id.equals(actorId) || is("admin"), 403, "FORBIDDEN", "Actor does not own this resource.");
    }

    /** Whether the actor may see test data or real data. */
    public boolean sees(boolean evaluationData) {
        return is("admin") || evaluation == evaluationData;
    }

    public void order(Map<String, Object> order) {
        boolean allowed = is("admin")
                || is("customer") && id.equals(Json.str(order.get("customer_id")))
                || is("restaurant") && id.equals(Json.str(order.get("restaurant_id")))
                || is("rider") && id.equals(Json.str(order.get("rider_id")));
        ApiException.require(allowed, 404, "NOT_FOUND", "Order not found.");
        ApiException.require(sees(Boolean.TRUE.equals(order.get("evaluation"))), 404, "NOT_FOUND", "Order not found.");
    }
}
