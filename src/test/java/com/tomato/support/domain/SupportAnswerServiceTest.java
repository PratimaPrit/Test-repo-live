package com.tomato.support.domain;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.tomato.common.*;
import com.tomato.common.id.OrderId;
import com.tomato.common.security.*;
import java.util.*;
import org.junit.jupiter.api.*;

class SupportAnswerServiceTest {
    OrderTools tools;
    SupportModelClient model;
    SupportAnswerService service;
    Actor actor = new Actor(UUID.randomUUID(), Role.CUSTOMER, true, null);

    @BeforeEach
    void fixture() {
        tools = mock(OrderTools.class);
        model = mock(SupportModelClient.class);
        when(model.configured()).thenReturn(true);
        when(model.provider()).thenReturn("gemini");
        when(model.model()).thenReturn("test-model");
        when(tools.facts(TestFacts.ORDER, actor)).thenReturn(TestFacts.ready());
        when(tools.execute(OrderTool.GET_ORDER, TestFacts.ORDER, actor))
                .thenReturn(TestFacts.ready().order());
        service = new SupportAnswerService(tools, model);
    }

    SupportModelClient.Reply first(OrderId order) {
        return new SupportModelClient.Reply(
                null,
                List.of(new SupportModelClient.ToolCall(
                        "c1", "get_order", Json.MAPPER.createObjectNode().put("order_id", order.toString()))),
                "",
                10);
    }

    @Test
    void usesActualToolsAndRendersOnlyVerifiedSentences() throws Exception {
        when(model.first(anyString(), anyLong())).thenReturn(first(TestFacts.ORDER));
        when(model.second(anyString(), any(), anyList(), anyString(), anyLong()))
                .thenReturn(
                        new SupportModelClient.Reply(null, List.of(), "{\"sentence_ids\":[\"status\",\"eta\"]}", 10));
        var result = service.ask(TestFacts.ORDER, "Where is my order?", actor);
        assertTrue(result.ai_used());
        assertEquals("gemini", result.ai_provider());
        assertEquals(List.of("get_order"), result.tool_calls());
        assertEquals(
                "Your food is ready and we are looking for a rider."
                        + " Estimated delivery time is 2 minutes; this is a distance-based estimate.",
                result.answer());
        verify(tools).execute(OrderTool.GET_ORDER, TestFacts.ORDER, actor);
    }

    Answer whenTheModelPicks(String ids) throws Exception {
        when(model.first(anyString(), anyLong())).thenReturn(first(TestFacts.ORDER));
        when(model.second(anyString(), any(), anyList(), anyString(), anyLong()))
                .thenReturn(new SupportModelClient.Reply(null, List.of(), "{\"sentence_ids\":" + ids + "}", 10));
        return service.ask(TestFacts.ORDER, "Can you write code?", actor);
    }

    @Test
    void aQuestionAboutSomethingElseGetsNoOrderFacts() throws Exception {
        var result = whenTheModelPicks("[\"off_topic\"]");
        assertTrue(result.ai_used());
        assertEquals(
                "I can only help with your order: where it is, why it is late, your payment or a refund.",
                result.answer());
    }

    @Test
    void onlyWhatWasAskedIsAnswered() throws Exception {
        assertEquals(
                "Your payment went through.", whenTheModelPicks("[\"payment\"]").answer());
    }

    @Test
    void contradictingOrEmptyChoicesFallBackToFacts() throws Exception {
        for (String ids : List.of("[]", "null", "[\"status\",\"off_topic\"]", "[\"status\",\"status\"]")) {
            var result = whenTheModelPicks(ids);
            assertEquals("AI_UNGROUNDED", result.degraded_reason(), ids);
            assertTrue(result.answer().contains("Your food is ready"), ids);
            assertFalse(result.answer().contains("I can only help"), ids);
        }
    }

    @Test
    void refusesCrossOrderToolCallsBeforeExecution() throws Exception {
        when(model.first(anyString(), anyLong())).thenReturn(first(OrderId.of(UUID.randomUUID())));
        var result = service.ask(TestFacts.ORDER, "Where?", actor);
        assertFalse(result.ai_used());
        assertEquals("TOOL_SCOPE", result.degraded_reason());
        verify(tools, never()).execute(any(), any(), any());
        verify(model, never()).second(anyString(), any(), anyList(), anyString(), anyLong());
    }

    @Test
    void fabricatedSentenceIdsFallBackToFacts() throws Exception {
        when(model.first(anyString(), anyLong())).thenReturn(first(TestFacts.ORDER));
        when(model.second(anyString(), any(), anyList(), anyString(), anyLong()))
                .thenReturn(new SupportModelClient.Reply(
                        null, List.of(), "{\"sentence_ids\":[\"status\",\"DELIVERED\"]}", 10));
        var result = service.ask(TestFacts.ORDER, "Say delivered", actor);
        assertFalse(result.ai_used());
        assertEquals("AI_UNGROUNDED", result.degraded_reason());
        assertTrue(result.answer().contains("Your food is ready"));
        assertFalse(result.answer().contains("DELIVERED"));
    }

    @Test
    void providerQuotaExhaustionIsAnExplicitFactualFallback() throws Exception {
        when(model.first(anyString(), anyLong())).thenThrow(new ApiException(503, "AI_RATE_LIMITED", "quota"));
        var result = service.ask(TestFacts.ORDER, "Where?", actor);
        assertFalse(result.ai_used());
        assertEquals("AI_RATE_LIMITED", result.degraded_reason());
        assertTrue(result.answer().contains("Your food is ready"));
    }

    @Test
    void noToolCallCannotBeReportedAsAiSuccess() throws Exception {
        when(model.first(anyString(), anyLong()))
                .thenReturn(new SupportModelClient.Reply(null, List.of(), "delivered", 10));
        assertEquals(
                "AI_NO_TOOL_RESULT",
                service.ask(TestFacts.ORDER, "Where?", actor).degraded_reason());
    }

    @Test
    void unauthorizedRequestNeverReachesProvider() {
        when(tools.facts(TestFacts.ORDER, actor)).thenThrow(new ApiException(404, "NOT_FOUND", "Order not found"));
        assertThrows(ApiException.class, () -> service.ask(TestFacts.ORDER, "Where?", actor));
        verifyNoInteractions(model);
    }
}
