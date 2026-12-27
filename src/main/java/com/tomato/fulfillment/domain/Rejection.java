package com.tomato.fulfillment.domain;

import com.tomato.common.id.OfferId;

/** The answer to a rider who declined. */
public record Rejection(OfferId offer_id, OfferStatus status) {}
