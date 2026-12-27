package com.tomato.support.domain;

import com.tomato.fulfillment.*;
import com.tomato.support.domain.Facts.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Turns the facts about an order into sentences for the customer. */
final class Sentences {
    private static final Duration TOLERANCE = Duration.ofMinutes(5);

    private Sentences() {}

    static LinkedHashMap<String, String> of(Facts facts) {
        var order = facts.order();
        var delays = facts.delays();
        boolean delivered = order.status() == OrderStatus.DELIVERED;

        var sentences = new LinkedHashMap<String, String>();
        sentences.put("status", status(order));
        if (order.status() == OrderStatus.CANCELLED) {
            sentences.put("refund", refund(order.refund_status()));
            return sentences;
        }
        sentences.put("payment", isPaid(order) ? "Your payment went through." : "Your payment has not arrived yet.");
        if (!delivered) sentences.put("eta", eta(facts.tracking()));
        var codes = delays.delay_reasons();
        boolean late = delays.target_passed();
        if (delivered) sentences.put("delay", late ? "It came later than promised." : "It came on time.");
        else sentences.put("delay", delay(late, facts.tracking(), codes));
        String reasons = reasons(codes, order);
        if (!reasons.isEmpty()) sentences.put("reasons", reasons);
        return sentences;
    }

    private static boolean isPaid(OrderFacts order) {
        return order.payment_status() == PaymentStatus.SUCCEEDED;
    }

    private static String status(OrderFacts order) {
        return switch (order.status()) {
            case PLACED -> "Your order has been placed.";
            case ACCEPTED -> "The restaurant has accepted your order.";
            case READY ->
                order.rider_id() == null
                        ? "Your food is ready and we are looking for a rider."
                        : "Your food is ready and your rider is on the way to collect it.";
            case PICKED_UP -> "Your rider has picked up your order and is on the way.";
            case DELIVERED -> "Your order has been delivered.";
            case CANCELLED -> "Your order was cancelled.";
        };
    }

    private static String refund(RefundStatus status) {
        return switch (status) {
            case NOT_REQUIRED -> "There is nothing to refund.";
            case PENDING -> "Your refund is on its way.";
            case SUCCEEDED -> "Your refund has been paid.";
        };
    }

    private static String eta(TrackingFacts tracking) {
        if (tracking.eta_seconds() == null) return "A reliable delivery ETA is not available yet.";
        return "Estimated delivery time is " + Math.ceilDiv(tracking.eta_seconds(), 60)
                + (tracking.eta_method() == EtaMethod.LIVE_TRAFFIC
                        ? " minutes in current traffic."
                        : " minutes; this is a distance-based estimate.");
    }

    private static String delay(boolean late, TrackingFacts tracking, List<DelayReason> codes) {
        if (late) return "Your order is later than promised.";
        if (willBeLate(tracking)) return "Your order may arrive later than promised.";
        return codes.equals(List.of(DelayReason.NOT_DELAYED))
                ? "Your order is on time."
                : "Your order should still arrive on time.";
    }

    /** Whether the ETA is clearly after the promised time. */
    private static boolean willBeLate(TrackingFacts tracking) {
        return tracking.eta_seconds() != null
                && Instant.now()
                        .plusSeconds(tracking.eta_seconds())
                        .isAfter(tracking.promised_delivery_at().plus(TOLERANCE));
    }

    private static String reasons(List<DelayReason> codes, OrderFacts order) {
        if (codes.equals(List.of(DelayReason.DELIVERY_DELAY))) return "We do not know the exact cause.";
        return codes.stream()
                .map(code -> reason(code, order))
                .flatMap(Optional::stream)
                .collect(Collectors.joining(" "));
    }

    /** Explains a delay in plain words. Lateness itself is not a reason. */
    private static Optional<String> reason(DelayReason code, OrderFacts order) {
        return Optional.ofNullable(
                switch (code) {
                    case PAYMENT_PENDING ->
                        isPaid(order)
                                ? "Your payment arrived late."
                                : "The restaurant can start once your payment arrives.";
                    case RESTAURANT_ACCEPTANCE_PENDING ->
                        order.status() == OrderStatus.PLACED
                                ? "The restaurant has not accepted your order yet."
                                : "The restaurant took longer than usual to accept your order.";
                    case PREPARATION_DELAY ->
                        order.status() == OrderStatus.ACCEPTED
                                ? "The restaurant is taking longer than usual to cook."
                                : "The restaurant took longer than usual to cook.";
                    case NO_AVAILABLE_RIDER ->
                        order.rider_id() == null
                                ? "No rider is free nearby yet."
                                : "It took a while until a rider was free nearby.";
                    case OFFER_TIMEOUT -> "A rider did not respond in time, so we had to ask another one.";
                    case RIDER_LOCATION_STALE -> "We have not heard from your rider for over a minute.";
                    case DELIVERY_DELAY, NOT_DELAYED -> null;
                });
    }
}
