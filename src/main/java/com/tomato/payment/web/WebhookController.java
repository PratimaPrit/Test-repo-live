package com.tomato.payment.web;

import com.tomato.payment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

/** Receives the payment webhook. */
@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments")
class WebhookController {
    record WebhookReceived(boolean received) {}

    private final MockProvider mockProvider;

    WebhookController(MockProvider mockProvider) {
        this.mockProvider = mockProvider;
    }

    @Operation(
            summary = "Mock payment provider webhook",
            description =
                    "X-Signature is t=<unix seconds>,v1=<hex HMAC-SHA256(secret, \"<t>.<raw body>\")>, at most 300 seconds old. An event ID that was already applied gets a 409. After a 200 the restaurant can accept the order.")
    @ApiResponse(responseCode = "200", description = "Payment applied")
    @PostMapping("/webhook")
    WebhookReceived mock(
            @RequestBody @Schema(implementation = PaymentEvent.class) byte[] body,
            @RequestHeader(value = "X-Signature", defaultValue = "") String signature) {
        mockProvider.receive(body, signature);
        return new WebhookReceived(true);
    }
}
