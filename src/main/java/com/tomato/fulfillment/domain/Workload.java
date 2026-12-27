package com.tomato.fulfillment.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** The slots a rider is using, and the records behind them. */
public record Workload(
        int capacity,

        @Schema(description = "Slots held by open offers") int reserved,

        @Schema(description = "Orders accepted and not delivered")
        int assigned,

        long pending_offers,
        long active_assignments) {}
