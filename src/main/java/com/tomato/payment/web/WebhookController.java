package com.tomato.payment.web;

import com.tomato.common.Json;
import com.tomato.payment.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** Receives the payment webhook. */
@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments")
class WebhookController {
    private final MockProvider mockProvider;

    WebhookController(MockProvider mockProvider) {
        this.mockProvider = mockProvider;
    }

    @Operation(
            summary = "Mock payment provider webhook",
            description =
                    "X-Signature is t=<unix seconds>,v1=<hex HMAC-SHA256(secret, \"<t>.<raw body>\")>, at most 300 seconds old. An event ID that was already applied gets a 409. After a 200 the restaurant can accept the order.")
    @ApiResponse(
            responseCode = "200",
            description = "Payment applied",
            content = @Content(schema = @Schema(implementation = ApiSchemas.WebhookReceived.class)))
    @PostMapping("/webhook")
    Map<String, Object> mock(
            @RequestBody @Schema(implementation = ApiSchemas.PaymentEvent.class) byte[] body,
            @RequestHeader(value = "X-Signature", defaultValue = "") String signature) {
        mockProvider.receive(body, signature);
        return Json.map("received", true);
    }
}
