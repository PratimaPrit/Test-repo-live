package com.tomato.common;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MoneyTest {
    @Test
    void exactMoney() {
        assertEquals(25050, Money.paise("250.50"));
        assertEquals("250.50", Money.rupees(25050L).toPlainString());
    }

    @Test
    void rejectsPrecisionOverflowAndNonPositive() {
        for (String s : new String[] {"0", "-1", "0.001", "100000.01", "NaN", "1e100"})
            assertThrows(ApiException.class, () -> Money.paise(s));
    }

    @Test
    void distance() {
        assertEquals(0, Geo.km(0, 0, 0, 0));
        assertEquals(111.19, Geo.km(0, 0, 1, 0), .1);
    }
}
