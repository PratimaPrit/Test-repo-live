package com.tomato.common.id;

import com.fasterxml.jackson.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of a dish on a menu, as the API shows it. */
@Schema(type = "string", example = "item_01h455vb4pex5vsknk084sn02q")
public record MenuItemId(UUID uuid) {
    private static final String PREFIX = "item";

    public static MenuItemId of(UUID uuid) {
        return uuid == null ? null : new MenuItemId(uuid);
    }

    /** Spring and Jackson read IDs through this method. */
    @JsonCreator
    public static MenuItemId valueOf(String text) {
        return new MenuItemId(Prefixed.read(PREFIX, text));
    }

    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(PREFIX, uuid);
    }
}
