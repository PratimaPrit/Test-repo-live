package com.tomato.location;

/** An online rider near a restaurant. */
public record NearbyRider(RiderPosition position, double distanceKm) {}
