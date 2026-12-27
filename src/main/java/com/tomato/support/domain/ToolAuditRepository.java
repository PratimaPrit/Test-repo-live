package com.tomato.support.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ToolAuditRepository extends JpaRepository<ToolAudit, UUID> {}
