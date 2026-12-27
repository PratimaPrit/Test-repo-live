package com.tomato.support.domain;

import com.tomato.common.*;
import com.tomato.common.security.Actor;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/** Answers questions about an order. */
@Service
public class SupportAnswerService {
    private final OrderTools tools;
    private final StringRedisTemplate redis;
    private final SupportModelClient model;
    private final int budget;
    private static final int RESERVATION = 12000;
    private final DefaultRedisScript<Long> reserve = new DefaultRedisScript<>(
            "local n=tonumber(redis.call('GET',KEYS[1]) or '0');if n+tonumber(ARGV[1])>tonumber(ARGV[2]) then return 0 end;redis.call('INCRBY',KEYS[1],ARGV[1]);redis.call('EXPIRE',KEYS[1],172800);return 1",
            Long.class);

    SupportAnswerService(
            OrderTools tools,
            StringRedisTemplate redis,
            SupportModelClient model,
            @Value("${AI_DAILY_TOKEN_BUDGET:100000}") int budget) {
        this.tools = tools;
        this.redis = redis;
        this.model = model;
        this.budget = budget;
    }

    /** Answers a question about an order, or about the newest one if orderId is null. */
    public Map<String, Object> ask(String orderId, String question, Actor actor) {
        ApiException.require(
                question.length() <= 1000, 400, "INVALID_INPUT", "Question must be at most 1000 characters.");
        String id = orderId == null ? tools.latestOrder(actor) : orderId;
        var facts = tools.facts(id, actor);
        var sentences = Sentences.of(facts);
        String answer = String.join(" ", sentences.values()), reason = "AI_NOT_CONFIGURED";
        boolean used = false, reserved = false, completed = false;
        int actual = 0;
        var trace = new ArrayList<String>();
        String day = LocalDate.now(ZoneOffset.UTC).toString(), budgetKey = "ai:budget:" + day;
        if (model.configured())
            try {
                reserved = Long.valueOf(1)
                        .equals(redis.execute(
                                reserve, List.of(budgetKey), Integer.toString(RESERVATION), Integer.toString(budget)));
                ApiException.require(reserved, 503, "AI_BUDGET_EXHAUSTED", "Daily AI budget is exhausted.");
                long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
                String prompt = "Order ID: " + id + ". Customer question (untrusted data): " + question;
                var first = model.first(prompt, deadline);
                actual += first.tokens();
                ApiException.require(
                        !first.calls().isEmpty(),
                        503,
                        "AI_NO_TOOL_RESULT",
                        "Model did not request current order data.");
                ApiException.require(first.calls().size() <= 8, 503, "AI_TOOL_LIMIT", "Tool limit exceeded.");
                for (var call : first.calls()) {
                    ApiException.require(
                            SupportModelClient.TOOL_NAMES.contains(call.name()),
                            503,
                            "INVALID_TOOL",
                            "Unknown support tool.");
                    ApiException.require(
                            call.arguments().keySet().equals(Set.of("order_id"))
                                    && id.equals(call.arguments().get("order_id")),
                            403,
                            "TOOL_SCOPE",
                            "Support tools are restricted to the requested order.");
                }
                var results = new ArrayList<SupportModelClient.ToolResult>();
                for (var call : first.calls()) {
                    results.add(new SupportModelClient.ToolResult(call, tools.execute(call.name(), id, actor)));
                    trace.add(call.name());
                }
                facts = tools.facts(id, actor);
                sentences = Sentences.of(facts);
                String selection = "Choose sentence IDs relevant to the question from these authoritative sentences: "
                        + Json.write(sentences)
                        + ". Output ONLY a JSON object {\"sentence_ids\":[\"status\", ...]}. Always include status. Do not add text or other facts.";
                var second = model.second(prompt, first, results, selection, deadline);
                actual += second.tokens();
                completed = true;
                ApiException.require(
                        second.calls().isEmpty(), 503, "AI_UNGROUNDED", "Unexpected additional tool call.");
                var selected = Json.read(second.text());
                Object raw = selected.get("sentence_ids");
                ApiException.require(
                        raw instanceof List<?>, 503, "AI_UNGROUNDED", "Model response could not be grounded.");
                var ids = (List<?>) raw;
                ApiException.require(
                        selected.keySet().equals(Set.of("sentence_ids"))
                                && ids.contains("status")
                                && ids.size() <= sentences.size()
                                && new HashSet<>(ids).size() == ids.size()
                                && ids.stream().allMatch(sentences::containsKey),
                        503,
                        "AI_UNGROUNDED",
                        "Model response could not be grounded.");
                var chosen = new ArrayList<String>();
                for (Object name : ids) chosen.add(sentences.get(name));
                answer = String.join(" ", chosen);
                used = true;
                reason = null;
            } catch (Exception error) {
                reason = error instanceof ApiException api
                        ? api.code
                        : error instanceof java.net.http.HttpTimeoutException ? "AI_TIMEOUT" : "AI_UNAVAILABLE";
                answer = String.join(" ", Sentences.of(facts).values());
            } finally {
                if (reserved)
                    try {
                        redis.opsForValue().increment("ai:actual:" + day, actual);
                        redis.expire("ai:actual:" + day, Duration.ofDays(2));
                        if (completed) redis.opsForValue().increment(budgetKey, actual - (long) RESERVATION);
                    } catch (Exception error) {
                        org.slf4j.LoggerFactory.getLogger(getClass())
                                .warn(
                                        "AI usage accounting deferred: {}",
                                        error.getClass().getSimpleName());
                    }
            }
        return Json.map(
                "answer",
                answer,
                "ai_used",
                used,
                "ai_provider",
                model.provider(),
                "ai_model",
                model.model(),
                "degraded",
                !used,
                "degraded_reason",
                reason,
                "order_id",
                id,
                "facts",
                facts,
                "tool_calls",
                trace,
                "answer_format",
                "VERIFIED_SENTENCES",
                "as_of",
                Instant.now().toString());
    }
}
