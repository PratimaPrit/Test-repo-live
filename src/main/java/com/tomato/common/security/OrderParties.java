package com.tomato.common.security;

import java.util.UUID;

/** Who an order belongs to. The rider is null until one accepts. */
public record OrderParties(UUID customerId, UUID restaurantId, UUID riderId, boolean evaluation) {}
