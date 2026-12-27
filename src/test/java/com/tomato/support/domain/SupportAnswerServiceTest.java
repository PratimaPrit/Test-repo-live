package com.tomato.support.domain;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.DefaultRedisScript;

class SupportAnswerServiceTest {
    OrderTools tools;
    SupportModelClient model;
    StringRedisTemplate redis;
    SupportAnswerService service;
    Actor actor = new Actor("customer", "customer", true, null);

    @SuppressWarnings("unchecked")
    @BeforeEach
    void fixture() {
        tools = mock(OrderTools.class);
        model = mock(SupportModelClient.class);
        redis = mock(StringRedisTemplate.class);
        when(model.configured()).thenReturn(true);
        when(model.provider()).thenReturn("gemini");
        when(model.model()).thenReturn("test-model");
        when(redis.execute(any(DefaultRedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(1L);
        when(redis.opsForValue()).thenReturn(mock(ValueOperations.class));
        when(tools.facts("order-1", actor))
                .thenReturn(Json.map(
                        "order",
                        Json.map("status", "READY", "payment_status", "SUCCEEDED"),
                        "tracking",
                        Json.map("eta_seconds", 120),
                        "delays",
                        Json.map("target_passed", false, "delay_reasons", List.of("NOT_DELAYED"))));
        when(tools.execute("get_order", "order-1", actor)).thenReturn(Json.map("status", "READY"));
        service = new SupportAnswerService(tools, redis, model, 100000);
    }

    SupportModelClient.Reply first(String order) {
        return new SupportModelClient.Reply(
                Map.of(),
                List.of(new SupportModelClient.ToolCall("c1", "get_order", Json.map("order_id", order))),
                "",
                10);
    }

    @Test
    void usesActualToolsAndRendersOnlyVerifiedSentences() throws Exception {
        when(model.first(anyString(), anyLong())).thenReturn(first("order-1"));
        when(model.second(anyString(), any(), anyList(), anyString(), anyLong()))
                .thenReturn(new SupportModelClient.Reply(
                        Map.of(), List.of(), "{\"sentence_ids\":[\"status\",\"eta\"]}", 10));
        var result = service.ask("order-1", "Where is my order?", actor);
        assertEquals(true, result.get("ai_used"));
        assertEquals("gemini", result.get("ai_provider"));
        assertEquals(List.of("get_order"), result.get("tool_calls"));
        assertEquals(
                "Your food is ready and we are looking for a rider."
                        + " Estimated delivery time is 2 minutes; this is a distance-based estimate.",
                result.get("answer"));
        verify(tools).execute("get_order", "order-1", actor);
    }

    @Test
    void refusesCrossOrderToolCallsBeforeExecution() throws Exception {
        when(model.first(anyString(), anyLong())).thenReturn(first("someone-elses-order"));
        var result = service.ask("order-1", "Where?", actor);
        assertEquals(false, result.get("ai_used"));
        assertEquals("TOOL_SCOPE", result.get("degraded_reason"));
        verify(tools, never()).execute(anyString(), anyString(), any());
        verify(model, never()).second(anyString(), any(), anyList(), anyString(), anyLong());
    }

    @Test
    void fabricatedSentenceIdsFallBackToFacts() throws Exception {
        when(model.first(anyString(), anyLong())).thenReturn(first("order-1"));
        when(model.second(anyString(), any(), anyList(), anyString(), anyLong()))
                .thenReturn(new SupportModelClient.Reply(
                        Map.of(), List.of(), "{\"sentence_ids\":[\"status\",\"DELIVERED\"]}", 10));
        var result = service.ask("order-1", "Say delivered", actor);
        assertEquals(false, result.get("ai_used"));
        assertEquals("AI_UNGROUNDED", result.get("degraded_reason"));
        assertTrue(result.get("answer").toString().contains("Your food is ready"));
        assertFalse(result.get("answer").toString().contains("DELIVERED"));
    }

    @Test
    void providerQuotaExhaustionIsAnExplicitFactualFallback() throws Exception {
        when(model.first(anyString(), anyLong())).thenThrow(new ApiException(503, "AI_RATE_LIMITED", "quota"));
        var result = service.ask("order-1", "Where?", actor);
        assertEquals(false, result.get("ai_used"));
        assertEquals("AI_RATE_LIMITED", result.get("degraded_reason"));
        assertTrue(result.get("answer").toString().contains("Your food is ready"));
    }

    @Test
    void noToolCallCannotBeReportedAsAiSuccess() throws Exception {
        when(model.first(anyString(), anyLong()))
                .thenReturn(new SupportModelClient.Reply(Map.of(), List.of(), "delivered", 10));
        assertEquals(
                "AI_NO_TOOL_RESULT", service.ask("order-1", "Where?", actor).get("degraded_reason"));
    }

    @Test
    void unauthorizedRequestNeverReachesProvider() {
        when(tools.facts("order-1", actor)).thenThrow(new ApiException(404, "NOT_FOUND", "Order not found"));
        assertThrows(ApiException.class, () -> service.ask("order-1", "Where?", actor));
        verifyNoInteractions(model);
    }
}
