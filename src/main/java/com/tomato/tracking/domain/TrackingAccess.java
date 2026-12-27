package com.tomato.tracking.domain;

import com.tomato.common.security.Actor;
import java.util.UUID;

/** What a tracking ticket allows. */
public record TrackingAccess(Actor actor, UUID orderId, long expiresAt) {}
