package com.tomato.payment.domain;

import com.tomato.common.*;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Handles the webhooks of the mock provider. */
@Service
public class MockProvider {
    private final PaymentService paymentService;
    private final boolean enabled;
    private final String secret;

    MockProvider(
            PaymentService paymentService,
            @Value("${ENABLE_EVAL_HOOKS:false}") boolean enabled,
            @Value("${EVAL_WEBHOOK_SECRET:}") String secret) {
        if (enabled && secret.isBlank())
            throw new IllegalArgumentException("EVAL_WEBHOOK_SECRET is required when ENABLE_EVAL_HOOKS is on");
        this.paymentService = paymentService;
        this.enabled = enabled;
        this.secret = secret;
    }

    public void receive(byte[] body, String signature) {
        ApiException.require(enabled, 404, "NOT_FOUND", "Endpoint is disabled.");
        Signatures.mock(signature, body, secret, System.currentTimeMillis() / 1000);
        var event = Checks.valid(Json.read(new String(body, StandardCharsets.UTF_8), PaymentEvent.class));
        ApiException.require(
                "payment.succeeded".equals(event.type()), 400, "INVALID_EVENT", "Unsupported payment event.");
        var paid = event.data();
        boolean applied =
                paymentService.apply(event.id(), paid.order_id().uuid(), Money.paise(paid.amount(), "amount"));
        ApiException.require(applied, 409, "WEBHOOK_REPLAY", "This webhook event was already processed.");
    }
}
