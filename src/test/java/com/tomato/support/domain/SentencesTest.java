package com.tomato.support.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.common.Json;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SentencesTest {
    private static Map<String, String> sentences(String status, String rider, boolean late, String... codes) {
        return sentences(status, rider, late, 40, codes);
    }

    private static Map<String, String> sentences(
            String status, String rider, boolean late, int minutesToPromise, String... codes) {
        return Sentences.of(Json.map(
                "order",
                Json.map(
                        "status",
                        status,
                        "payment_status",
                        "PLACED".equals(status) ? "PENDING" : "SUCCEEDED",
                        "refund_status",
                        "PENDING",
                        "rider_id",
                        rider),
                "tracking",
                Json.map(
                        "eta_seconds",
                        610,
                        "eta_method",
                        "LIVE_TRAFFIC",
                        "promised_delivery_at",
                        Instant.now().plus(Duration.ofMinutes(minutesToPromise))),
                "delays",
                Json.map("target_passed", late, "delay_reasons", List.of(codes))));
    }

    @Test
    void reasonsArePlainWordsThatFitTheMoment() {
        assertEquals(
                "The restaurant can start once your payment arrives. The restaurant has not accepted your order yet.",
                sentences("PLACED", null, false, "PAYMENT_PENDING", "RESTAURANT_ACCEPTANCE_PENDING")
                        .get("reasons"));
        assertEquals(
                "The restaurant is taking longer than usual to cook.",
                sentences("ACCEPTED", null, false, "PREPARATION_DELAY").get("reasons"));
        assertEquals(
                "No rider is free nearby yet. A rider did not respond in time, so we had to ask another one.",
                sentences("READY", null, false, "NO_AVAILABLE_RIDER", "OFFER_TIMEOUT")
                        .get("reasons"));
        assertEquals(
                "Your payment arrived late. The restaurant took longer than usual to accept your order."
                        + " The restaurant took longer than usual to cook."
                        + " It took a while until a rider was free nearby."
                        + " We have not heard from your rider for over a minute.",
                sentences(
                                "PICKED_UP",
                                "rider",
                                true,
                                "PAYMENT_PENDING",
                                "RESTAURANT_ACCEPTANCE_PENDING",
                                "PREPARATION_DELAY",
                                "NO_AVAILABLE_RIDER",
                                "RIDER_LOCATION_STALE",
                                "DELIVERY_DELAY")
                        .get("reasons"));
    }

    @Test
    void lateWithoutAKnownCauseSaysSo() {
        var late = sentences("PICKED_UP", "rider", true, "DELIVERY_DELAY");
        assertEquals("Your order is later than promised.", late.get("delay"));
        assertEquals("We do not know the exact cause.", late.get("reasons"));
    }

    @Test
    void onTimeIsSaidOnlyWhenTheEtaFitsThePromise() {
        var onTime = sentences("READY", null, false, "NOT_DELAYED");
        assertEquals("Your order is on time.", onTime.get("delay"));
        assertFalse(onTime.containsKey("reasons"));
        assertEquals(
                "Your order should still arrive on time.",
                sentences("ACCEPTED", null, false, "PREPARATION_DELAY").get("delay"));
        assertEquals(
                "Your order may arrive later than promised.",
                sentences("ACCEPTED", null, false, 4, "PREPARATION_DELAY").get("delay"));
        assertEquals(
                "It came on time.",
                sentences("DELIVERED", "rider", false, "NOT_DELAYED").get("delay"));
    }

    @Test
    void aFinishedOrderIsNotTalkedAboutAsIfItWereComing() {
        var delivered = sentences("DELIVERED", "rider", true, "PREPARATION_DELAY", "DELIVERY_DELAY");
        assertEquals("Your order has been delivered.", delivered.get("status"));
        assertEquals("It came later than promised.", delivered.get("delay"));
        assertFalse(delivered.containsKey("eta"));
        assertEquals(
                List.of("Your order was cancelled.", "Your refund is on its way."),
                List.copyOf(sentences("CANCELLED", null, true, "NOT_DELAYED").values()));
    }

    @Test
    void noAnswerShowsAnInternalCode() {
        for (String status : List.of("PLACED", "ACCEPTED", "READY", "PICKED_UP", "DELIVERED", "CANCELLED"))
            for (String rider : Arrays.asList(null, "rider"))
                for (String code : List.of(
                        "NOT_DELAYED",
                        "PAYMENT_PENDING",
                        "RESTAURANT_ACCEPTANCE_PENDING",
                        "PREPARATION_DELAY",
                        "NO_AVAILABLE_RIDER",
                        "OFFER_TIMEOUT",
                        "RIDER_LOCATION_STALE",
                        "DELIVERY_DELAY")) {
                    String answer = String.join(
                            " ", sentences(status, rider, true, code).values());
                    assertFalse(answer.replace("ETA", "").matches(".*[A-Z]{2,}.*"), answer);
                }
    }

    @Test
    void theEtaTellsWhetherItKnowsTheTraffic() {
        assertEquals(
                "Estimated delivery time is 11 minutes in current traffic.",
                sentences("PICKED_UP", "rider", false, "NOT_DELAYED").get("eta"));
    }
}
