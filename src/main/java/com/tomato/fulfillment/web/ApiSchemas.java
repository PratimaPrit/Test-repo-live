package com.tomato.fulfillment.web;

import com.tomato.common.id.MenuItemId;
import com.tomato.fulfillment.*;
import com.tomato.fulfillment.domain.*;
import jakarta.validation.constraints.*;
import java.util.List;

/** The JSON around what the services take and return. */
final class ApiSchemas {
    private ApiSchemas() {}

    record StatusChange(
            @NotNull OrderStatus status, @Size(max = 500) String reason) {}

    record Orders(List<OrderView> orders) {}

    record Offers(List<OpenOffer> offers) {}

    record Menu(List<MenuItemView> items) {}

    record Created(MenuItemId id) {}

    record Delays(List<DelayReport> orders) {}
}
