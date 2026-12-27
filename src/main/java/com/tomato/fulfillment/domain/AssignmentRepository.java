package com.tomato.fulfillment.domain;

import java.util.*;
import org.springframework.data.jpa.repository.*;

interface AssignmentRepository extends JpaRepository<Assignment, UUID> {
    Optional<Assignment> findByOrderIdAndStatus(UUID orderId, AssignmentStatus status);

    Optional<Assignment> findFirstByOrderIdOrderByAssignedAtDesc(UUID orderId);

    long countByOrderId(UUID orderId);

    long countByOrderIdAndStatus(UUID orderId, AssignmentStatus status);

    long countByRiderIdAndStatus(UUID riderId, AssignmentStatus status);
}
