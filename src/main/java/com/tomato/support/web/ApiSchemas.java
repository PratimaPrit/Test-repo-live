package com.tomato.support.web;

import com.tomato.common.id.OrderId;
import com.tomato.support.domain.*;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;

/** The JSON around what the services take and return. */
final class ApiSchemas {
    private ApiSchemas() {}

    record Question(
            @Schema(description = "The customer's newest order if left out")
            OrderId order_id,

            @NotBlank @Size(max = 1000) @Schema(example = "Where is my order?")
            String question) {}

    record NewTicket(
            @NotNull OrderId order_id,
            @NotBlank @Size(max = 2000) String message) {}

    record Tickets(List<TicketView> tickets) {}

    record TicketUpdate(
            @NotNull TicketStatus status,
            @NotBlank @Size(max = 2000) String note) {}
}
