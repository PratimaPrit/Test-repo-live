package com.tomato.common.id;

import com.fasterxml.jackson.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The ID of a support ticket, as the API shows it. */
@Schema(type = "string", example = "ticket_01h455vb4pex5vsknk084sn02q")
public record TicketId(UUID uuid) {
    private static final String PREFIX = "ticket";

    public static TicketId of(UUID uuid) {
        return uuid == null ? null : new TicketId(uuid);
    }

    /** Spring and Jackson read IDs through this method. */
    @JsonCreator
    public static TicketId valueOf(String text) {
        return new TicketId(Prefixed.read(PREFIX, text));
    }

    @Override
    @JsonValue
    public String toString() {
        return Prefixed.write(PREFIX, uuid);
    }
}
