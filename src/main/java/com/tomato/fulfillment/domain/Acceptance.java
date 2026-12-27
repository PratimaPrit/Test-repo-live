package com.tomato.fulfillment.domain;

import com.tomato.common.id.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** The answer to a rider who accepted. */
public record Acceptance(
        OfferId offer_id,
        OrderId order_id,
        RiderId rider_id,
        @Schema(example = "ACCEPTED") OfferStatus assignment_status,
        Instant assigned_at) {
    static Acceptance of(Offer offer) {
        return new Acceptance(
                OfferId.of(offer.id),
                OrderId.of(offer.orderId),
                RiderId.of(offer.riderId),
                offer.status,
                offer.finishedAt);
    }
}
