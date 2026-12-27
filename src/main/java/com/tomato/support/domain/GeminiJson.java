package com.tomato.support.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.*;
import tools.jackson.databind.JsonNode;

/** The JSON of the Gemini API, as far as we use it. */
final class GeminiJson {
    private GeminiJson() {}

    record Request(
            Content systemInstruction,
            List<JsonNode> contents,
            List<Tools> tools,
            ToolConfig toolConfig,
            GenerationConfig generationConfig) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Content(String role, List<Part> parts) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Part(String text, FunctionResponse functionResponse) {
        static Part text(String text) {
            return new Part(text, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record FunctionResponse(String id, String name, Record response) {}

    record Tools(List<Function> functionDeclarations) {}

    record Function(String name, String description, ToolSchema parameters) {}

    record ToolConfig(FunctionCallingConfig functionCallingConfig) {}

    record FunctionCallingConfig(String mode) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record GenerationConfig(int maxOutputTokens, String responseMimeType) {}

    /** The content stays as it came, because Gemini wants it back unchanged. */
    record Candidate(JsonNode content) {}

    record Usage(Integer totalTokenCount) {}

    record Response(List<Candidate> candidates, Usage usageMetadata) {}

    record Answer(List<AnswerPart> parts) {}

    record AnswerPart(String text, Boolean thought, FunctionCall functionCall) {}

    record FunctionCall(String id, String name, JsonNode args) {}
}
