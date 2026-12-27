package com.tomato.payment.domain;

import java.time.Instant;
import org.springframework.data.jpa.repository.*;

interface ProviderEventRepository extends JpaRepository<ProviderEvent, String> {
    /** Saves an event, or returns 0 if it is already there. */
    @Modifying
    @Query("insert into ProviderEvent(id, receivedAt) values (:id, :now) on conflict do nothing")
    int claim(String id, Instant now);
}
