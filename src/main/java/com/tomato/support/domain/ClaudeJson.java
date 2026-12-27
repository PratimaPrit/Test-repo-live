package com.tomato.support.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.*;
import tools.jackson.databind.JsonNode;

/** The JSON of the Claude API, as far as we use it. */
final class ClaudeJson {
    private ClaudeJson() {}

    record Request(
            String model,
            int max_tokens,
            String system,
            List<Message> messages,
            List<Tool> tools,
            ToolChoice tool_choice) {}

    /** The content is ours, or the model's own words sent back unchanged. */
    record Message(String role, JsonNode content) {}

    record Tool(String name, String description, ToolSchema input_schema) {}

    record ToolChoice(String type) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Block(String type, String text, String tool_use_id, String content) {
        static Block text(String text) {
            return new Block("text", text, null, null);
        }

        static Block toolResult(String toolUseId, String content) {
            return new Block("tool_result", null, toolUseId, content);
        }
    }

    record Response(JsonNode content, Usage usage) {}

    record Usage(Integer input_tokens, Integer output_tokens) {}

    record AnswerBlock(String type, String text, String id, String name, JsonNode input) {}
}
