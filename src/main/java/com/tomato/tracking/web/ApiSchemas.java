package com.tomato.tracking.web;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.*;

/** The JSON of this module, for the API docs. */
final class ApiSchemas {
    private ApiSchemas() {}

    record TicketRequest(@Schema(requiredMode = REQUIRED) UUID order_id) {}

    record TrackingTicket(
            @Schema(description = "Single use") String ticket,
            @Schema(description = "Seconds", example = "60") int expires_in) {}
}
