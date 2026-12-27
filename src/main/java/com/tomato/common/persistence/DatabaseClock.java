package com.tomato.common.persistence;

import jakarta.persistence.EntityManager;
import java.time.Instant;

/** Reads the time from the database. */
public final class DatabaseClock {
    private DatabaseClock() {}

    public static Instant now(EntityManager entities) {
        return entities.createQuery("select function(clock_timestamp as Instant)", Instant.class)
                .getSingleResult();
    }
}
