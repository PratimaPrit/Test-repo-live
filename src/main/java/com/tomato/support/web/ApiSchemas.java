package com.tomato.support.web;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.*;

/** The JSON of this module, for the API docs. */
final class ApiSchemas {
    private ApiSchemas() {}

    record Question(
            @Schema(description = "The customer's newest order if left out")
            UUID order_id,

            @Schema(requiredMode = REQUIRED, maxLength = 1000, example = "Where is my order?")
            String question) {}

    record Answer(
            @Schema(example = "Your rider has picked up your order and is on the way.")
            String answer,

            @Schema(description = "Whether a model chose the lookups and sentences")
            boolean ai_used,

            String ai_provider,
            String ai_model,
            boolean degraded,

            @Schema(nullable = true, description = "Why no model was used", example = "AI_NOT_CONFIGURED")
            String degraded_reason,

            UUID order_id,

            @Schema(description = "The live order, tracking and delay data behind the answer")
            Map<String, Object> facts,

            @Schema(description = "Tools the model called") List<String> tool_calls,
            String answer_format,
            Instant as_of) {}

    record NewTicket(
            @Schema(requiredMode = REQUIRED) UUID order_id,

            @Schema(requiredMode = REQUIRED, maxLength = 2000)
            String message) {}

    record TicketOpened(UUID id, UUID order_id, String status, String message) {}

    record Ticket(
            UUID id,
            UUID order_id,
            UUID customer_id,
            boolean evaluation,
            String message,

            @Schema(allowableValues = {"OPEN", "IN_PROGRESS", "RESOLVED"})
            String status,

            @Schema(nullable = true) String resolution,
            Instant created_at,
            Instant updated_at) {}

    record Tickets(List<Ticket> tickets) {}

    record TicketUpdate(
            @Schema(
                    requiredMode = REQUIRED,
                    allowableValues = {"OPEN", "IN_PROGRESS", "RESOLVED"})
            String status,

            @Schema(requiredMode = REQUIRED, maxLength = 2000)
            String note) {}
}
