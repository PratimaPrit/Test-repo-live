package com.tomato.common.security;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Locale;

public enum Role {
    @JsonProperty("customer")
    CUSTOMER,
    @JsonProperty("restaurant")
    RESTAURANT,
    @JsonProperty("rider")
    RIDER,
    @JsonProperty("admin")
    ADMIN;

    /** The role as a token names it. */
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    static Role of(String code) {
        return valueOf(code.toUpperCase(Locale.ROOT));
    }
}
