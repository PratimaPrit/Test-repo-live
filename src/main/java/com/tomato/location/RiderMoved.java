package com.tomato.location;

import java.util.UUID;

/** The message sent when a rider reports a position. */
public record RiderMoved(UUID rider_id) {}
