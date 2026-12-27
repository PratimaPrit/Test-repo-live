package com.tomato.common.id;

import com.fasterxml.jackson.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of an offer, as the API shows it. */
@Schema(type = "string", example = "offer_01h455vb4pex5vsknk084sn02q")
public record OfferId(UUID uuid) {
    private static final String PREFIX = "offer";

    public static OfferId of(UUID uuid) {
        return uuid == null ? null : new OfferId(uuid);
    }

    /** Spring and Jackson read IDs through this method. */
    @JsonCreator
    public static OfferId valueOf(String text) {
        return new OfferId(Prefixed.read(PREFIX, text));
    }

    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(PREFIX, uuid);
    }
}
