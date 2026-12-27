package com.tomato.fulfillment;

import com.tomato.common.id.OrderId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/** Whether an order is late, and why. */
@Schema(name = "Delay")
public record DelayReport(
        OrderId order_id,
        OrderStatus status,
        boolean is_late,
        boolean target_passed,
        List<DelayReason> delay_reasons,
        Instant as_of,
        long order_version) {}
