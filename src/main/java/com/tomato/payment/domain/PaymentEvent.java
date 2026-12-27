package com.tomato.payment.domain;

import com.tomato.common.id.OrderId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** What the payment provider sends. */
public record PaymentEvent(
        @NotBlank @Size(max = 200) @Schema(description = "Each event ID takes effect once", example = "evt_1")
        String id,

        @Schema(
                requiredMode = Schema.RequiredMode.REQUIRED,
                allowableValues = {"payment.succeeded"})
        String type,

        @NotNull @Valid Data data) {
    @Schema(name = "PaymentData")
    public record Data(
            @NotNull OrderId order_id,

            @Schema(
                    requiredMode = Schema.RequiredMode.REQUIRED,
                    description = "INR; must equal the order total",
                    example = "250")
            BigDecimal amount) {}
}
