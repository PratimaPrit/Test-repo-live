package com.tomato.fulfillment.domain;

import com.tomato.common.Money;
import com.tomato.common.id.MenuItemId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** A dish as the API shows it. */
@Schema(name = "MenuItem")
public record MenuItemView(MenuItemId id, String name, BigDecimal price, String currency, boolean available) {
    static MenuItemView of(MenuItem item) {
        return new MenuItemView(
                MenuItemId.of(item.id), item.name, Money.rupees(item.pricePaise), "INR", item.available);
    }
}
