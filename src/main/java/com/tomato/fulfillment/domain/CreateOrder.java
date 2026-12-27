package com.tomato.fulfillment.domain;

import com.tomato.common.Point;
import com.tomato.common.id.RestaurantId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

/** A request for a new order. */
public record CreateOrder(
        @NotNull RestaurantId restaurant_id,

        @Schema(description = "Required for live orders. Test orders may send only a total.")
        List<@NotNull(message = "must not have empty entries") @Valid CartItem> items,

        @Schema(
                description = "INR, test orders only. Must match the prices when items are sent with prices.",
                example = "250")
        BigDecimal total,

        @NotNull @Valid Point delivery_location,

        @Size(max = 500) @Schema(description = "Required for live orders")
        String delivery_address,

        @Size(max = 500) String notes) {
    /** The same request with every amount written the same way, so that 250 and 250.0 are equal. */
    CreateOrder canonical() {
        return new CreateOrder(
                restaurant_id,
                items == null ? null : items.stream().map(CartItem::canonical).toList(),
                plain(total),
                delivery_location,
                delivery_address,
                notes);
    }

    static BigDecimal plain(BigDecimal amount) {
        return amount == null ? null : amount.stripTrailingZeros();
    }
}
