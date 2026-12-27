package com.tomato.fulfillment.domain;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.tomato.common.id.MenuItemId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** One line of a new order. */
public record CartItem(
        @Schema(description = "Required for live orders") MenuItemId menu_item_id,

        @Size(max = 200) @Schema(description = "Test orders only, for an item that is not on the menu", example = "Masala dosa")
        String name,

        @Schema(description = "Test orders only, with name", example = "250")
        BigDecimal price,

        @JsonAlias("qty") @Min(1) @Max(20) @Schema(defaultValue = "1")
        Integer quantity) {
    public CartItem {
        if (quantity == null) quantity = 1;
    }

    CartItem canonical() {
        return new CartItem(menu_item_id, name, CreateOrder.plain(price), quantity);
    }
}
