package com.tomato.fulfillment;

import java.util.UUID;

/** Announces that an order has to be refunded. */
public record RefundDue(UUID orderId) {}
