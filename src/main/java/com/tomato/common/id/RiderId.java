package com.tomato.common.id;

import com.fasterxml.jackson.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of a rider, as the API shows it. */
@Schema(type = "string", example = "rider_01h455vb4pex5vsknk084sn02q")
public record RiderId(UUID uuid) {
    private static final String PREFIX = "rider";

    public static RiderId of(UUID uuid) {
        return uuid == null ? null : new RiderId(uuid);
    }

    /** Spring and Jackson read IDs through this method. */
    @JsonCreator
    public static RiderId valueOf(String text) {
        return new RiderId(Prefixed.read(PREFIX, text));
    }

    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(PREFIX, uuid);
    }
}
