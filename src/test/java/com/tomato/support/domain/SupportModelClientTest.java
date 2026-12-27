package com.tomato.support.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import com.tomato.common.*;
import com.tomato.common.id.OrderId;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;

class SupportModelClientTest {
    HttpServer server;
    List<JsonNode> bodies = new CopyOnWriteArrayList<>();
    List<String> keys = new CopyOnWriteArrayList<>();
    List<String> queries = new CopyOnWriteArrayList<>();
    List<String> responses;
    int status = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var index = new AtomicInteger();
        server.createContext("/model", exchange -> {
            bodies.add(Json.MAPPER.readTree(exchange.getRequestBody().readAllBytes()));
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

    static final OrderId ORDER = TestFacts.ORDER;
    static final String CHOICE = "{\\\"sentence_ids\\\":[\\\"status\\\"]}";

    static String gemini(String part) {
        return """
                {"candidates":[{"content":{"role":"model","parts":[%s]}}],"usageMetadata":{"totalTokenCount":20}}""".formatted(part);
    }

    static List<SupportModelClient.ToolResult> resultOf(SupportModelClient.Reply reply) {
        return List.of(new SupportModelClient.ToolResult(
                reply.calls().getFirst(), TestFacts.ready().order()));
    }

    String sent(int turn, String path) {
        return bodies.get(turn).at(path).asString();
    }

    @Test
    void geminiRoundTripPreservesCallsAndOpaqueMetadata() throws Exception {
        String modelPart = """
                {"functionCall":{"id":"call-1","name":"get_order","args":{"order_id":"%s"}},"thoughtSignature":"opaque"}""".formatted(ORDER);
        responses = List.of(gemini(modelPart), gemini("{\"text\":\"" + CHOICE + "\"}"));
        var client = client("gemini");
        var first = client.first("question", deadline());
        assertEquals("get_order", first.calls().getFirst().name());
        assertTrue(first.calls().getFirst().asksOnlyFor(ORDER));
        assertFalse(first.calls().getFirst().asksOnlyFor(OrderId.of(UUID.randomUUID())));
        assertEquals(20, first.tokens());
        var second = client.second("question", first, resultOf(first), "Select sentence IDs", deadline());
        assertEquals("{\"sentence_ids\":[\"status\"]}", second.text());
        assertEquals(List.of("local-test-key", "local-test-key"), keys);
        assertEquals(List.of("", ""), queries);
        assertEquals("ANY", sent(0, "/toolConfig/functionCallingConfig/mode"));
        assertEquals("question", sent(0, "/contents/0/parts/0/text"));
        assertEquals("get_order", sent(0, "/tools/0/functionDeclarations/0/name"));
        assertEquals("string", sent(0, "/tools/0/functionDeclarations/0/parameters/properties/order_id/type"));
        assertEquals("NONE", sent(1, "/toolConfig/functionCallingConfig/mode"));
        assertEquals("application/json", sent(1, "/generationConfig/responseMimeType"));
        assertEquals(Json.MAPPER.readTree(modelPart), bodies.get(1).at("/contents/1/parts/0"));
        assertEquals("call-1", sent(1, "/contents/2/parts/0/functionResponse/id"));
        assertEquals("READY", sent(1, "/contents/2/parts/0/functionResponse/response/status"));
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
        responses = List.of("""
                {"content":[{"type":"tool_use","id":"c1","name":"get_tracking","input":{"order_id":"%s"}}],"usage":{"input_tokens":12,"output_tokens":8}}""".formatted(ORDER), "{\"content\":[{\"type\":\"text\",\"text\":\"" + CHOICE + "\"}]}");
        var client = client("claude");
        var first = client.first("question", deadline());
        var second = client.second("question", first, resultOf(first), "Choose", deadline());
        assertEquals("{\"sentence_ids\":[\"status\"]}", second.text());
        assertEquals(20, first.tokens());
        assertEquals("any", sent(0, "/tool_choice/type"));
        assertEquals("question", sent(0, "/messages/0/content"));
        assertEquals(
                "false",
                bodies.get(0).at("/tools/0/input_schema/additionalProperties").toString());
        assertEquals("none", sent(1, "/tool_choice/type"));
        assertEquals("tool_use", sent(1, "/messages/1/content/0/type"));
        assertEquals("c1", sent(1, "/messages/2/content/0/tool_use_id"));
        assertEquals("Choose", sent(1, "/messages/2/content/1/text"));
    }
}
