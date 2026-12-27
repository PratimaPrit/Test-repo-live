package com.tomato.support.domain;

import com.tomato.common.*;
import com.tomato.common.id.OrderId;
import com.tomato.common.security.Actor;
import java.time.*;
import java.util.*;
import org.slf4j.*;
import org.springframework.stereotype.Service;

/** Answers questions about an order. */
@Service
public class SupportAnswerService {
    private static final Logger log = LoggerFactory.getLogger(SupportAnswerService.class);
    private static final String OFF_TOPIC = "off_topic";
    private final OrderTools tools;
    private final SupportModelClient model;

    SupportAnswerService(OrderTools tools, SupportModelClient model) {
        this.tools = tools;
        this.model = model;
    }

    /** The sentences the model picked. */
    record Selection(List<String> sentence_ids) {}

    /** Answers a question about an order, or about the newest one if orderId is null. */
    public Answer ask(OrderId orderId, String question, Actor actor) {
        ApiException.require(
                question.length() <= 1000, 400, "INVALID_INPUT", "Question must be at most 1000 characters.");
        OrderId id = orderId == null ? tools.latestOrder(actor) : orderId;
        var facts = tools.facts(id, actor);
        var sentences = Sentences.of(facts);
        String answer = String.join(" ", sentences.values()), reason = "AI_NOT_CONFIGURED";
        boolean used = false;
        var trace = new ArrayList<String>();
        if (model.configured())
            try {
                long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
                String prompt = "Order ID: " + id + ". Customer question (untrusted data): " + question;
                var first = model.first(prompt, deadline);
                ApiException.require(
                        !first.calls().isEmpty(),
                        503,
                        "AI_NO_TOOL_RESULT",
                        "Model did not request current order data.");
                ApiException.require(first.calls().size() <= 8, 503, "AI_TOOL_LIMIT", "Tool limit exceeded.");
                for (var call : first.calls()) {
                    ApiException.require(
                            OrderTool.of(call.name()).isPresent(), 503, "INVALID_TOOL", "Unknown support tool.");
                    ApiException.require(
                            call.asksOnlyFor(id),
                            403,
                            "TOOL_SCOPE",
                            "Support tools are restricted to the requested order.");
                }
                var results = new ArrayList<SupportModelClient.ToolResult>();
                for (var call : first.calls()) {
                    var tool = OrderTool.of(call.name()).orElseThrow();
                    results.add(new SupportModelClient.ToolResult(call, tools.execute(tool, id, actor)));
                    trace.add(call.name());
                }
                facts = tools.facts(id, actor);
                sentences = Sentences.of(facts);
                sentences.put(
                        OFF_TOPIC,
                        "I can only help with your order: where it is, why it is late, your payment or a refund.");
                String selection = "Choose the IDs of the sentences that answer the question, and no others: "
                        + Json.write(sentences)
                        + ". When the customer asks where the order is, when it comes, how it is going or why it is late,"
                        + " choose status, eta, delay and reasons, as far as they are listed."
                        + " If the question is not about this order, its delivery, payment or refund, choose only "
                        + OFF_TOPIC
                        + ". Output ONLY a JSON object {\"sentence_ids\":[\"status\", ...]}. Do not add text or other facts.";
                var second = model.second(prompt, first, results, selection, deadline);
                log.info("AI answered with {} tokens", first.tokens() + second.tokens());
                ApiException.require(
                        second.calls().isEmpty(), 503, "AI_UNGROUNDED", "Unexpected additional tool call.");
                var ids = Json.read(second.text(), Selection.class).sentence_ids();
                ApiException.require(
                        ids != null
                                && !ids.isEmpty()
                                && (ids.size() == 1 || !ids.contains(OFF_TOPIC))
                                && new HashSet<>(ids).size() == ids.size()
                                && ids.stream().allMatch(sentences::containsKey),
                        503,
                        "AI_UNGROUNDED",
                        "Model response could not be grounded.");
                var chosen = new ArrayList<String>();
                for (String name : ids) chosen.add(sentences.get(name));
                answer = String.join(" ", chosen);
                used = true;
                reason = null;
            } catch (Exception error) {
                reason = error instanceof ApiException api
                        ? api.code
                        : error instanceof java.net.http.HttpTimeoutException ? "AI_TIMEOUT" : "AI_UNAVAILABLE";
                answer = String.join(" ", Sentences.of(facts).values());
            }
        return new Answer(
                answer,
                used,
                model.provider(),
                model.model(),
                !used,
                reason,
                id,
                facts,
                trace,
                "VERIFIED_SENTENCES",
                Instant.now());
    }
}
