package com.tomato.tracking.domain;

import com.tomato.common.*;
import com.tomato.common.security.*;
import com.tomato.fulfillment.OrdersApi;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** Creates and checks tracking tickets. */
@Service
public class TrackingTicketService {
    private static final Duration LIFETIME = Duration.ofSeconds(60);
    private final OrdersApi orders;
    private final StringRedisTemplate redis;
    private final Tokens tokens;

    TrackingTicketService(OrdersApi orders, StringRedisTemplate redis, Tokens tokens) {
        this.orders = orders;
        this.redis = redis;
        this.tokens = tokens;
    }

    public Map<String, Object> issue(String orderId, Actor actor) {
        actor.order(orders.view(orderId));
        long expiresAt = tokens.verify(actor.token()).getExpiresAt().getEpochSecond();
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var access = Json.map(
                "actor_id",
                actor.id(),
                "role",
                actor.role(),
                "evaluation",
                actor.evaluation(),
                "order_id",
                orderId,
                "expires",
                expiresAt);
        redis.opsForValue().set(key(ticket), Json.write(access), LIFETIME);
        return Json.map("ticket", ticket, "expires_in", LIFETIME.toSeconds());
    }

    /** Uses up a ticket. */
    public TrackingAccess consume(String ticket) {
        ApiException.require(
                ticket != null && ticket.length() < 200, 401, "INVALID_TICKET", "A tracking ticket is required.");
        String stored = redis.opsForValue().getAndDelete(key(ticket));
        ApiException.require(stored != null, 401, "INVALID_TICKET", "Tracking ticket is expired or used.");
        var access = Json.read(stored);
        long expiresAt = ((Number) access.get("expires")).longValue();
        ApiException.require(expiresAt > Instant.now().getEpochSecond(), 401, "TOKEN_EXPIRED", "Access token expired.");
        var actor = new Actor(
                Json.text(access, "actor_id"),
                Json.text(access, "role"),
                Boolean.TRUE.equals(access.get("evaluation")),
                null);
        String orderId = Json.text(access, "order_id");
        actor.order(orders.view(orderId));
        return new TrackingAccess(actor, orderId, expiresAt);
    }

    /** Makes the Redis key of a ticket. */
    static String key(String ticket) {
        try {
            return "ws:ticket:"
                    + HexFormat.of()
                            .formatHex(MessageDigest.getInstance("SHA-256")
                                    .digest(ticket.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
