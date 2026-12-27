package com.tomato.tracking.domain;

import com.tomato.common.security.Actor;

/** What a tracking ticket allows. */
public record TrackingAccess(Actor actor, String orderId, long expiresAt) {}
