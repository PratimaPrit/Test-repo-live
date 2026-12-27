package com.tomato.payment.domain;

import java.util.*;
import org.springframework.data.jpa.repository.*;

interface RefundRepository extends JpaRepository<Refund, UUID> {
    /** Orders whose refund is still open, oldest first. */
    @Query("select r.orderId from Refund r where r.status = PENDING order by r.updatedAt limit 100")
    List<UUID> pendingOrders();
}
