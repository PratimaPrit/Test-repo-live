package com.tomato.support.domain;

import java.util.*;

/** The lookups the AI model may ask for. */
enum OrderTool {
    GET_ORDER,
    GET_TRACKING,
    GET_DELAY_EVIDENCE;

    /** The name the model knows it by. */
    String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    static Optional<OrderTool> of(String code) {
        return Arrays.stream(values()).filter(tool -> tool.code().equals(code)).findFirst();
    }
}
