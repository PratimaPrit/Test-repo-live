package com.tomato.common.id;

import com.fasterxml.jackson.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of a refund, as the API shows it. */
@Schema(type = "string", example = "refund_01h455vb4pex5vsknk084sn02q")
public record RefundId(UUID uuid) {
    private static final String PREFIX = "refund";

    public static RefundId of(UUID uuid) {
        return uuid == null ? null : new RefundId(uuid);
    }

    /** Spring and Jackson read IDs through this method. */
    @JsonCreator
    public static RefundId valueOf(String text) {
        return new RefundId(Prefixed.read(PREFIX, text));
    }

    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(PREFIX, uuid);
    }
}
