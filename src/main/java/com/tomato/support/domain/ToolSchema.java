package com.tomato.support.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.*;

/** Tells a model which arguments a lookup takes. */
@JsonInclude(JsonInclude.Include.NON_NULL)
record ToolSchema(String type, Map<String, Property> properties, List<String> required, Boolean additionalProperties) {
    static final String DESCRIPTION = "Read authorized current order evidence. Never changes an order.";

    record Property(String type) {}

    static ToolSchema orderId(Boolean additionalProperties) {
        return new ToolSchema(
                "object", Map.of("order_id", new Property("string")), List.of("order_id"), additionalProperties);
    }
}
