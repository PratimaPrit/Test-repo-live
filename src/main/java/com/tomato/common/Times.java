package com.tomato.common;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

public final class Times {
    private Times() {}

    /** The current time. */
    public static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }
}
