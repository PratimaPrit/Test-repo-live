package com.tomato.fulfillment;

/** Why an order is late or stuck. */
public enum DelayReason {
    PAYMENT_PENDING,
    RESTAURANT_ACCEPTANCE_PENDING,
    PREPARATION_DELAY,
    NO_AVAILABLE_RIDER,
    OFFER_TIMEOUT,
    RIDER_LOCATION_STALE,
    DELIVERY_DELAY,
    NOT_DELAYED
}
