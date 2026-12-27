package com.tomato.support.domain;

import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;

interface TicketRepository extends JpaRepository<Ticket, UUID> {
    List<Ticket> findTop100ByOrderByCreatedAtDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Ticket> findLockedById(UUID id);
}
