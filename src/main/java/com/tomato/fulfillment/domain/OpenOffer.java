package com.tomato.fulfillment.domain;

import com.tomato.common.id.*;
import java.util.UUID;

/** An offer the rider can still accept. */
public record OpenOffer(OfferId offer_id, OrderId order_id) {
    /** For the query that reads it. */
    public OpenOffer(UUID offerId, UUID orderId) {
        this(OfferId.of(offerId), OrderId.of(orderId));
    }
}
