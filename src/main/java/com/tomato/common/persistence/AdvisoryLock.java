package com.tomato.common.persistence;

import jakarta.persistence.EntityManager;

/** Locks a key in PostgreSQL until the transaction ends. */
public final class AdvisoryLock {
    private AdvisoryLock() {}

    /** Waits for the key and locks it. */
    public static void hold(EntityManager entities, long scope, String key) {
        entities.createQuery(
                        "select function(pg_advisory_xact_lock as String,function(hashtextextended as Long,:key,:scope))",
                        String.class)
                .setParameter("key", key)
                .setParameter("scope", scope)
                .getSingleResult();
    }
}
