package com.tomato.common.id;

import com.fasterxml.jackson.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of a restaurant, as the API shows it. */
@Schema(type = "string", example = "restaurant_01h455vb4pex5vsknk084sn02q")
public record RestaurantId(UUID uuid) {
    private static final String PREFIX = "restaurant";

    public static RestaurantId of(UUID uuid) {
        return uuid == null ? null : new RestaurantId(uuid);
    }

    /** Spring and Jackson read IDs through this method. */
    @JsonCreator
    public static RestaurantId valueOf(String text) {
        return new RestaurantId(Prefixed.read(PREFIX, text));
    }

    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(PREFIX, uuid);
    }
}
