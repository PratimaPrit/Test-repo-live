package com.tomato.tracking;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.*;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** The JSON this service reads and writes, as shown in the API docs. Handlers build and check the same fields by name. */
final class ApiSchemas {
 private ApiSchemas(){}
 record TicketRequest(@Schema(requiredMode=REQUIRED) UUID order_id){}
 record Ticket(@Schema(description="Single use") String ticket,@Schema(description="Seconds",example="60") int expires_in){}
}
