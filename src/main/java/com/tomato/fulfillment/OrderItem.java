package com.tomato.fulfillment;

import com.tomato.common.id.MenuItemId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public record OrderItem(
        @Schema(nullable = true) MenuItemId menu_item_id,
        String name,
        int quantity,
        @Schema(nullable = true) BigDecimal unit_price) {}
