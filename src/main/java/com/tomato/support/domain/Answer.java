package com.tomato.support.domain;

import com.tomato.common.id.OrderId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/** An answer made of verified facts. */
public record Answer(
        @Schema(example = "Your rider has picked up your order and is on the way.")
        String answer,

        @Schema(description = "Whether a model chose the lookups and sentences")
        boolean ai_used,

        String ai_provider,
        String ai_model,
        boolean degraded,

        @Schema(nullable = true, description = "Why no model was used", example = "AI_NOT_CONFIGURED")
        String degraded_reason,

        OrderId order_id,

        @Schema(description = "The live order, tracking and delay data behind the answer")
        Facts facts,

        @Schema(description = "Tools the model called") List<String> tool_calls,
        String answer_format,
        Instant as_of) {}
