package com.tomato.fulfillment;

import java.util.UUID;

/** A message about an order on the queue. */
public record OrderMessage(UUID id, String type, Data data) {
    public record Data(UUID order_id) {}
}
