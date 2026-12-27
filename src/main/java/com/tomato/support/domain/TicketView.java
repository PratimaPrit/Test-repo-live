package com.tomato.support.domain;

import com.tomato.common.id.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** A ticket as the API shows it. */
@Schema(name = "Ticket")
public record TicketView(
        TicketId id,
        OrderId order_id,
        CustomerId customer_id,
        boolean evaluation,
        String message,
        TicketStatus status,
        @Schema(nullable = true) String resolution,
        Instant created_at,
        Instant updated_at) {}
