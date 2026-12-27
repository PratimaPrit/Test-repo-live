package com.tomato.support.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.fulfillment.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SentencesTest {
    private static Map<String, String> sentences(
            OrderStatus status, boolean rider, boolean late, DelayReason... codes) {
        return sentences(status, rider, late, 40, codes);
    }

    private static Map<String, String> sentences(
            OrderStatus status, boolean rider, boolean late, int minutesToPromise, DelayReason... codes) {
        return Sentences.of(TestFacts.of(
                status, rider, EtaMethod.LIVE_TRAFFIC, 610, late, Duration.ofMinutes(minutesToPromise), codes));
    }

    @Test
    void reasonsArePlainWordsThatFitTheMoment() {
        assertEquals(
                "The restaurant can start once your payment arrives. The restaurant has not accepted your order yet.",
                sentences(
                                OrderStatus.PLACED,
                                false,
                                false,
                                DelayReason.PAYMENT_PENDING,
                                DelayReason.RESTAURANT_ACCEPTANCE_PENDING)
                        .get("reasons"));
        assertEquals(
                "The restaurant is taking longer than usual to cook.",
                sentences(OrderStatus.ACCEPTED, false, false, DelayReason.PREPARATION_DELAY)
                        .get("reasons"));
        assertEquals(
                "No rider is free nearby yet. A rider did not respond in time, so we had to ask another one.",
                sentences(OrderStatus.READY, false, false, DelayReason.NO_AVAILABLE_RIDER, DelayReason.OFFER_TIMEOUT)
                        .get("reasons"));
        assertEquals(
                "Your payment arrived late. The restaurant took longer than usual to accept your order."
                        + " The restaurant took longer than usual to cook."
                        + " It took a while until a rider was free nearby."
                        + " We have not heard from your rider for over a minute.",
                sentences(
                                OrderStatus.PICKED_UP,
                                true,
                                true,
                                DelayReason.PAYMENT_PENDING,
                                DelayReason.RESTAURANT_ACCEPTANCE_PENDING,
                                DelayReason.PREPARATION_DELAY,
                                DelayReason.NO_AVAILABLE_RIDER,
                                DelayReason.RIDER_LOCATION_STALE,
                                DelayReason.DELIVERY_DELAY)
                        .get("reasons"));
    }

    @Test
    void lateWithoutAKnownCauseSaysSo() {
        var late = sentences(OrderStatus.PICKED_UP, true, true, DelayReason.DELIVERY_DELAY);
        assertEquals("Your order is later than promised.", late.get("delay"));
        assertEquals("We do not know the exact cause.", late.get("reasons"));
    }

    @Test
    void onTimeIsSaidOnlyWhenTheEtaFitsThePromise() {
        var onTime = sentences(OrderStatus.READY, false, false, DelayReason.NOT_DELAYED);
        assertEquals("Your order is on time.", onTime.get("delay"));
        assertFalse(onTime.containsKey("reasons"));
        assertEquals(
                "Your order should still arrive on time.",
                sentences(OrderStatus.ACCEPTED, false, false, DelayReason.PREPARATION_DELAY)
                        .get("delay"));
        assertEquals(
                "Your order may arrive later than promised.",
                sentences(OrderStatus.ACCEPTED, false, false, 4, DelayReason.PREPARATION_DELAY)
                        .get("delay"));
        assertEquals(
                "It came on time.",
                sentences(OrderStatus.DELIVERED, true, false, DelayReason.NOT_DELAYED)
                        .get("delay"));
    }

    @Test
    void aFinishedOrderIsNotTalkedAboutAsIfItWereComing() {
        var delivered =
                sentences(OrderStatus.DELIVERED, true, true, DelayReason.PREPARATION_DELAY, DelayReason.DELIVERY_DELAY);
        assertEquals("Your order has been delivered.", delivered.get("status"));
        assertEquals("It came later than promised.", delivered.get("delay"));
        assertFalse(delivered.containsKey("eta"));
        assertEquals(
                List.of("Your order was cancelled.", "Your refund is on its way."),
                List.copyOf(sentences(OrderStatus.CANCELLED, false, true, DelayReason.NOT_DELAYED)
                        .values()));
    }

    @Test
    void noAnswerShowsAnInternalCode() {
        for (var status : OrderStatus.values())
            for (boolean rider : List.of(false, true))
                for (var code : DelayReason.values()) {
                    String answer = String.join(
                            " ", sentences(status, rider, true, code).values());
                    assertFalse(answer.replace("ETA", "").matches(".*[A-Z]{2,}.*"), answer);
                }
    }

    @Test
    void theEtaTellsWhetherItKnowsTheTraffic() {
        assertEquals(
                "Estimated delivery time is 11 minutes in current traffic.",
                sentences(OrderStatus.PICKED_UP, true, false, DelayReason.NOT_DELAYED)
                        .get("eta"));
    }
}
