package com.tomato.support.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface TicketAuditRepository extends JpaRepository<TicketAudit, UUID> {}
