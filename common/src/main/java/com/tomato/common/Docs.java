package com.tomato.common;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.*;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** Schemas shared by the API docs of every service. */
public final class Docs {
    private Docs() {}
    public record Point(@Schema(requiredMode=REQUIRED,example="12.9716") double lat,@Schema(requiredMode=REQUIRED,example="77.5946") double lng) {}
    public record ErrorResponse(@Schema(requiredMode=REQUIRED) ErrorBody error) {}
    public record ErrorBody(@Schema(requiredMode=REQUIRED,description="Stable machine-readable code",example="INVALID_INPUT") String code,@Schema(requiredMode=REQUIRED) String message,@Schema(requiredMode=REQUIRED,description="field names the request field or header at fault, when there is one",example="{\"field\":\"restaurant_id\"}") Map<String,String> details,@Schema(requiredMode=REQUIRED) String request_id) {}
}
