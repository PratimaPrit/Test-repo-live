package com.tomato.support.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import com.tomato.common.*;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;

class SupportModelClientTest {
    HttpServer server;
    List<Map<String, Object>> bodies = new CopyOnWriteArrayList<>();
    List<String> keys = new CopyOnWriteArrayList<>();
    List<String> queries = new CopyOnWriteArrayList<>();
    List<String> responses;
    int status = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var index = new AtomicInteger();
        server.createContext("/model", exchange -> {
            bodies.add(Json.read(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            keys.add(Objects.toString(
                    exchange.getRequestHeaders().getFirst("x-goog-api-key"),
                    Objects.toString(exchange.getRequestHeaders().getFirst("x-api-key"), "")));
            queries.add(Objects.toString(exchange.getRequestURI().getQuery(), ""));
            byte[] bytes = responses
                    .get(Math.min(index.getAndIncrement(), responses.size() - 1))
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    SupportModelClient client(String provider) {
        return new SupportModelClient(
                provider,
                "local-test-key",
                "test-model",
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/model"),
                HttpClient.newHttpClient());
    }

    long deadline() {
        return System.nanoTime() + Duration.ofSeconds(5).toNanos();
    }

    static String gemini(Object parts) {
        return Json.write(Json.map(
                "candidates",
                List.of(Json.map("content", Json.map("role", "model", "parts", parts))),
                "usageMetadata",
                Json.map("totalTokenCount", 20)));
    }

    @Test
    void geminiRoundTripPreservesCallsAndOpaqueMetadata() throws Exception {
        var modelPart = Json.map(
                "functionCall",
                Json.map("id", "call-1", "name", "get_order", "args", Json.map("order_id", "order-1")),
                "thoughtSignature",
                "opaque-test-signature");
        responses = List.of(
                gemini(List.of(modelPart)), gemini(List.of(Json.map("text", "{\"sentence_ids\":[\"status\"]}"))));
        var client = client("gemini");
        var first = client.first("question", deadline());
        assertEquals("get_order", first.calls().getFirst().name());
        assertEquals(20, first.tokens());
        var second = client.second(
                "question",
                first,
                List.of(new SupportModelClient.ToolResult(first.calls().getFirst(), Json.map("status", "READY"))),
                "Select sentence IDs",
                deadline());
        assertEquals("{\"sentence_ids\":[\"status\"]}", second.text());
        assertEquals(List.of("local-test-key", "local-test-key"), keys);
        assertEquals(List.of("", ""), queries);
        assertEquals(
                "ANY",
                Json.object(Json.object(bodies.get(0).get("toolConfig")).get("functionCallingConfig"))
                        .get("mode"));
        assertEquals(
                "NONE",
                Json.object(Json.object(bodies.get(1).get("toolConfig")).get("functionCallingConfig"))
                        .get("mode"));
        var turns = (List<?>) bodies.get(1).get("contents");
        assertEquals(modelPart, ((List<?>) Json.object(turns.get(1)).get("parts")).getFirst());
        var result = Json.object(((List<?>) Json.object(turns.get(2)).get("parts")).getFirst());
        assertEquals("call-1", Json.object(result.get("functionResponse")).get("id"));
        assertEquals(
                "READY",
                Json.object(Json.object(result.get("functionResponse")).get("response"))
                        .get("status"));
    }

    @Test
    void providerQuotaErrorsHaveExplicitFallbackCode() {
        responses = List.of("{}");
        status = 429;
        assertEquals(
                "AI_RATE_LIMITED",
                assertThrows(ApiException.class, () -> client("gemini").first("question", deadline())).code);
    }

    @Test
    void providerCredentialErrorsHaveExplicitFallbackCode() {
        responses = List.of("{}");
        status = 403;
        assertEquals(
                "AI_AUTH_FAILED",
                assertThrows(ApiException.class, () -> client("gemini").first("question", deadline())).code);
    }

    @Test
    void blockedOrEmptyGeminiResponsesAreRejected() {
        responses = List.of("{\"candidates\":[]}");
        assertEquals(
                "AI_EMPTY_RESPONSE",
                assertThrows(ApiException.class, () -> client("gemini").first("question", deadline())).code);
    }

    @Test
    void claudeRemainsCompatible() throws Exception {
        responses = List.of(
                Json.write(Json.map(
                        "content",
                        List.of(Json.map(
                                "type",
                                "tool_use",
                                "id",
                                "c1",
                                "name",
                                "get_tracking",
                                "input",
                                Json.map("order_id", "order-1"))),
                        "usage",
                        Json.map("input_tokens", 12, "output_tokens", 8))),
                Json.write(Json.map(
                        "content", List.of(Json.map("type", "text", "text", "{\"sentence_ids\":[\"status\"]}")))));
        var client = client("claude");
        var first = client.first("question", deadline());
        client.second(
                "question",
                first,
                List.of(new SupportModelClient.ToolResult(first.calls().getFirst(), Json.map("eta_seconds", 120))),
                "Choose",
                deadline());
        assertEquals(20, first.tokens());
        assertEquals("any", Json.object(bodies.get(0).get("tool_choice")).get("type"));
        assertEquals("none", Json.object(bodies.get(1).get("tool_choice")).get("type"));
        var turns = (List<?>) bodies.get(1).get("messages");
        var results = (List<?>) Json.object(turns.get(2)).get("content");
        assertEquals("c1", Json.object(results.getFirst()).get("tool_use_id"));
    }
}
