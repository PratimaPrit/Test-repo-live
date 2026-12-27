package com.tomato.fulfillment.domain;

import com.tomato.common.Money;
import com.tomato.common.id.MenuItemId;
import com.tomato.fulfillment.OrderItem;
import java.math.BigDecimal;
import java.util.*;

/** What was ordered, as the database keeps it. */
record Cart(List<Line> items) {
    record Line(UUID menu_item_id, String name, int quantity, BigDecimal unit_price) {
        static Line of(MenuItem item, int quantity) {
            return new Line(item.id, item.name, quantity, Money.rupees(item.pricePaise));
        }

        OrderItem toView() {
            return new OrderItem(MenuItemId.of(menu_item_id), name, quantity, unit_price);
        }
    }

    List<OrderItem> toView() {
        return items.stream().map(Line::toView).toList();
    }
}
