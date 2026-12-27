package com.tomato.common.id;

import com.fasterxml.jackson.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of an order, as the API shows it. */
@Schema(type = "string", example = "order_01h455vb4pex5vsknk084sn02q")
public record OrderId(UUID uuid) {
    private static final String PREFIX = "order";

    public static OrderId of(UUID uuid) {
        return uuid == null ? null : new OrderId(uuid);
    }

    /** Spring and Jackson read IDs through this method. */
    @JsonCreator
    public static OrderId valueOf(String text) {
        return new OrderId(Prefixed.read(PREFIX, text));
    }

    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(PREFIX, uuid);
    }
}
