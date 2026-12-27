package com.tomato.common;

import java.math.BigDecimal;

public final class Money {
    private static final long HIGHEST_PAISE = 10_000_000;

    private Money() {}

    /** An amount in rupees as paise. */
    public static long paise(BigDecimal amount, String field) {
        try {
            long value = amount == null ? 0 : amount.movePointRight(2).longValueExact();
            if (value > 0 && value <= HIGHEST_PAISE) return value;
        } catch (ArithmeticException e) {
            // Refused below, like every other amount we can't take.
        }
        throw ApiException.invalid(
                field,
                "INVALID_AMOUNT",
                field + " must be a positive INR amount with at most two decimal places and at most 100000 rupees.");
    }

    public static BigDecimal rupees(long paise) {
        return BigDecimal.valueOf(paise, 2);
    }
}
