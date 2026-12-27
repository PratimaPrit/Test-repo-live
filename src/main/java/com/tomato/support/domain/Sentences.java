package com.tomato.support.domain;

import com.tomato.common.Json;
import com.tomato.fulfillment.OrdersApi;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Turns the facts about an order into sentences for the customer. */
final class Sentences {
    private static final Duration TOLERANCE = Duration.ofMinutes(5);

    private Sentences() {}

    static LinkedHashMap<String, String> of(Map<String, Object> facts) {
        var order = Json.object(facts.get("order"));
        var tracking = Json.object(facts.get("tracking"));
        var delays = Json.object(facts.get("delays"));
        boolean delivered = "DELIVERED".equals(order.get("status"));
        boolean cancelled = "CANCELLED".equals(order.get("status"));

        var sentences = new LinkedHashMap<String, String>();
        sentences.put("status", status(order));
        if (cancelled) {
            sentences.put("refund", refund((String) order.get("refund_status")));
            return sentences;
        }
        sentences.put("payment", isPaid(order) ? "Your payment went through." : "Your payment has not arrived yet.");
        if (!delivered) sentences.put("eta", eta(tracking));
        var codes = (List<?>) delays.get("delay_reasons");
        boolean late = Boolean.TRUE.equals(delays.get("target_passed"));
        if (delivered) sentences.put("delay", late ? "It came later than promised." : "It came on time.");
        else sentences.put("delay", delay(late, tracking, codes));
        String reasons = reasons(codes, order);
        if (!reasons.isEmpty()) sentences.put("reasons", reasons);
        return sentences;
    }

    private static boolean isPaid(Map<String, Object> order) {
        return "SUCCEEDED".equals(order.get("payment_status"));
    }

    private static String status(Map<String, Object> order) {
        return switch ((String) order.get("status")) {
            case "PLACED" -> "Your order has been placed.";
            case "ACCEPTED" -> "The restaurant has accepted your order.";
            case "READY" ->
                order.get("rider_id") == null
                        ? "Your food is ready and we are looking for a rider."
                        : "Your food is ready and your rider is on the way to collect it.";
            case "PICKED_UP" -> "Your rider has picked up your order and is on the way.";
            case "DELIVERED" -> "Your order has been delivered.";
            case "CANCELLED" -> "Your order was cancelled.";
            default -> throw new IllegalArgumentException("No sentence for " + order.get("status"));
        };
    }

    private static String refund(String status) {
        return switch (status) {
            case "NOT_REQUIRED" -> "There is nothing to refund.";
            case "PENDING" -> "Your refund is on its way.";
            case "SUCCEEDED" -> "Your refund has been paid.";
            default -> throw new IllegalArgumentException("No sentence for " + status);
        };
    }

    private static String eta(Map<String, Object> tracking) {
        if (!(tracking.get("eta_seconds") instanceof Number seconds))
            return "A reliable delivery ETA is not available yet.";
        return "Estimated delivery time is " + (long) Math.ceil(seconds.doubleValue() / 60)
                + (OrdersApi.LIVE_TRAFFIC.equals(tracking.get("eta_method"))
                        ? " minutes in current traffic."
                        : " minutes; this is a distance-based estimate.");
    }

    private static String delay(boolean late, Map<String, Object> tracking, List<?> codes) {
        if (late) return "Your order is later than promised.";
        if (willBeLate(tracking)) return "Your order may arrive later than promised.";
        return codes.equals(List.of("NOT_DELAYED"))
                ? "Your order is on time."
                : "Your order should still arrive on time.";
    }

    /** Whether the ETA is clearly after the promised time. */
    private static boolean willBeLate(Map<String, Object> tracking) {
        return tracking.get("eta_seconds") instanceof Number seconds
                && tracking.get("promised_delivery_at") instanceof Instant promised
                && Instant.now().plusSeconds(seconds.longValue()).isAfter(promised.plus(TOLERANCE));
    }

    private static String reasons(List<?> codes, Map<String, Object> order) {
        if (codes.equals(List.of("DELIVERY_DELAY"))) return "We do not know the exact cause.";
        return codes.stream()
                .filter(code -> !code.equals("DELIVERY_DELAY") && !code.equals("NOT_DELAYED"))
                .map(code -> reason((String) code, order))
                .collect(Collectors.joining(" "));
    }

    /** Explains a delay code in plain words. */
    private static String reason(String code, Map<String, Object> order) {
        return switch (code) {
            case "PAYMENT_PENDING" ->
                isPaid(order) ? "Your payment arrived late." : "The restaurant can start once your payment arrives.";
            case "RESTAURANT_ACCEPTANCE_PENDING" ->
                "PLACED".equals(order.get("status"))
                        ? "The restaurant has not accepted your order yet."
                        : "The restaurant took longer than usual to accept your order.";
            case "PREPARATION_DELAY" ->
                "ACCEPTED".equals(order.get("status"))
                        ? "The restaurant is taking longer than usual to cook."
                        : "The restaurant took longer than usual to cook.";
            case "NO_AVAILABLE_RIDER" ->
                order.get("rider_id") == null
                        ? "No rider is free nearby yet."
                        : "It took a while until a rider was free nearby.";
            case "OFFER_TIMEOUT" -> "A rider did not respond in time, so we had to ask another one.";
            case "RIDER_LOCATION_STALE" -> "We have not heard from your rider for over a minute.";
            default -> throw new IllegalArgumentException("No sentence for " + code);
        };
    }
}
