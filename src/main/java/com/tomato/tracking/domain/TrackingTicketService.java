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

    /** What Redis keeps about a ticket. The access token is not part of it. */
    record Stored(UUID actor_id, Role role, boolean evaluation, UUID order_id, long expires) {}

    public TrackingTicket issue(UUID orderId, Actor actor) {
        actor.order(orders.view(orderId).parties());
        long expiresAt = tokens.verify(actor.token()).getExpiresAt().getEpochSecond();
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var stored = new Stored(actor.id(), actor.role(), actor.evaluation(), orderId, expiresAt);
        redis.opsForValue().set(key(ticket), Json.write(stored), LIFETIME);
        return new TrackingTicket(ticket, LIFETIME.toSeconds());
    }

    /** Uses up a ticket. */
    public TrackingAccess consume(String ticket) {
        ApiException.require(
                ticket != null && ticket.length() < 200, 401, "INVALID_TICKET", "A tracking ticket is required.");
        String text = redis.opsForValue().getAndDelete(key(ticket));
        ApiException.require(text != null, 401, "INVALID_TICKET", "Tracking ticket is expired or used.");
        var stored = Json.read(text, Stored.class);
        ApiException.require(
                stored.expires() > Instant.now().getEpochSecond(), 401, "TOKEN_EXPIRED", "Access token expired.");
        var actor = new Actor(stored.actor_id(), stored.role(), stored.evaluation(), null);
        actor.order(orders.view(stored.order_id()).parties());
        return new TrackingAccess(actor, stored.order_id(), stored.expires());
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
