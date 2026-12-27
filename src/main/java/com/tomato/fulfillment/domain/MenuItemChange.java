package com.tomato.fulfillment.domain;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** What to change on a dish. Fields that are left out stay as they are. */
public record MenuItemChange(@Size(max = 200) String name, BigDecimal price, Boolean available) {}
