package com.tomato.common.id;

import com.fasterxml.jackson.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of a customer, as the API shows it. */
@Schema(type = "string", example = "customer_01h455vb4pex5vsknk084sn02q")
public record CustomerId(UUID uuid) {
    private static final String PREFIX = "customer";

    public static CustomerId of(UUID uuid) {
        return uuid == null ? null : new CustomerId(uuid);
    }

    /** Spring and Jackson read IDs through this method. */
    @JsonCreator
    public static CustomerId valueOf(String text) {
        return new CustomerId(Prefixed.read(PREFIX, text));
    }

    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(PREFIX, uuid);
    }
}
