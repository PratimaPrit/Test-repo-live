package com.tomato.payment.web;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** The JSON of this module, for the API docs. */
final class ApiSchemas {
    private ApiSchemas() {}

    record PaymentStatus(
            UUID order_id,

            @Schema(allowableValues = {"PENDING", "SUCCEEDED"})
            String payment_status,

            @Schema(allowableValues = {"NOT_REQUIRED", "PENDING", "SUCCEEDED"})
            String refund_status,

            List<Payment> payments,
            List<Refund> refunds) {}

    record Payment(BigDecimal amount, String currency, Instant created_at) {}

    record Refund(UUID refund_id, String status, Instant updated_at) {}

    record PaymentEvent(
            @Schema(
                    requiredMode = REQUIRED,
                    maxLength = 200,
                    description = "Each event ID takes effect once",
                    example = "evt_1")
            String id,

            @Schema(
                    requiredMode = REQUIRED,
                    allowableValues = {"payment.succeeded"})
            String type,

            @Schema(requiredMode = REQUIRED) PaymentData data) {}

    record PaymentData(
            @Schema(requiredMode = REQUIRED) UUID order_id,

            @Schema(requiredMode = REQUIRED, description = "INR; must equal the order total", example = "250")
            BigDecimal amount) {}

    record WebhookReceived(boolean received) {}
}
