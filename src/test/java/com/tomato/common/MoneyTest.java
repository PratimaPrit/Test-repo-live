package com.tomato.common;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {
    @Test
    void exactMoney() {
        assertEquals(25050, Money.paise(new BigDecimal("250.50"), "total"));
        assertEquals("250.50", Money.rupees(25050).toPlainString());
    }

    @Test
    void rejectsPrecisionOverflowAndNonPositive() {
        for (String s : new String[] {"0", "-1", "0.001", "100000.01", "1e100", "1e999999999"})
            assertThrows(ApiException.class, () -> Money.paise(new BigDecimal(s), "total"), s);
        assertEquals("total", assertThrows(ApiException.class, () -> Money.paise(null, "total")).field);
    }

    @Test
    void distance() {
        assertEquals(0, Geo.km(0, 0, 0, 0));
        assertEquals(111.19, Geo.km(0, 0, 1, 0), .1);
    }
}
