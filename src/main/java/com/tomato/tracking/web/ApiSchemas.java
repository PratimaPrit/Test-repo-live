package com.tomato.tracking.web;

import com.tomato.common.id.OrderId;
import jakarta.validation.constraints.NotNull;

/** The JSON of this module's requests. */
final class ApiSchemas {
    private ApiSchemas() {}

    record TicketRequest(@NotNull OrderId order_id) {}
}
