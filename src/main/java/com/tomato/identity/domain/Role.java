package com.tomato.identity.domain;

import java.util.Locale;

public enum Role {
    CUSTOMER,
    RESTAURANT,
    RIDER,
    ADMIN;

    /** The role as text. */
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
