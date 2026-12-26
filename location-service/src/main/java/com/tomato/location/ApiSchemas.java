package com.tomato.location;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.*;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** The JSON this service reads and writes, as shown in the API docs. Handlers build and check the same fields by name. */
final class ApiSchemas {
 private ApiSchemas(){}
 record Ping(@Schema(requiredMode=REQUIRED,minimum="-85.05112878",maximum="85.05112878",example="12.9716") double lat,@Schema(requiredMode=REQUIRED,minimum="-180",maximum="180",example="77.5946") double lng,@Schema(description="Optional ordering: within a session, a ping with an older sequence is refused",maxLength=128) String session_id,Integer sequence,@Schema(description="Optional device time; older pings are refused") Instant recorded_at){}
 record Received(UUID rider_id,Instant received_at,boolean online){}
}
