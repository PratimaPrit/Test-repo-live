package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.messaging.Broker;
import com.tomato.fulfillment.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends the saved messages to RabbitMQ. */
@Component
class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int BATCH = 200;
    private static final long CONFIRM_SECONDS = 5;
    private final OutboxRepository outbox;
    private final RabbitTemplate rabbit;

    OutboxPublisher(OutboxRepository outbox, RabbitTemplate rabbit) {
        this.outbox = outbox;
        this.rabbit = rabbit;
    }

    /** Sends batch after batch until nothing is waiting or something goes wrong. */
    @Scheduled(fixedDelay = 100)
    void publish() {
        try {
            while (publishBatch() == BATCH) {}
        } catch (RuntimeException e) {
            log.warn("Outbox deferred: {}", e.getClass().getSimpleName());
        }
    }

    /** Sends one batch and returns how many messages RabbitMQ has stored. The others are sent again later. */
    private int publishBatch() {
        var batch = outbox.findByPublishedAtIsNullOrderByCreatedAt(Limit.of(BATCH));
        if (batch.isEmpty()) return 0;
        var confirmations = rabbit.invoke(channel -> send(batch, channel));
        awaitAll(confirmations);
        var stored = new ArrayList<UUID>();
        for (int i = 0; i < batch.size(); i++)
            if (isStored(batch.get(i), confirmations.get(i))) stored.add(batch.get(i).id);
        if (!stored.isEmpty()) outbox.published(stored, Times.now());
        if (stored.size() < batch.size()) log.warn("Outbox deferred: {} messages", batch.size() - stored.size());
        return stored.size();
    }

    private static List<CorrelationData> send(List<OutboxMessage> batch, RabbitOperations channel) {
        var confirmations = new ArrayList<CorrelationData>();
        for (var message : batch) {
            var confirmation = new CorrelationData(message.id.toString());
            channel.send(Broker.EXCHANGE, message.eventType, toAmqp(message), confirmation);
            confirmations.add(confirmation);
        }
        return confirmations;
    }

    private static Message toAmqp(OutboxMessage message) {
        var body = new OrderMessage(message.id, message.eventType, message.payload);
        return MessageBuilder.withBody(Json.write(body).getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json")
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(message.id.toString())
                .build();
    }

    /** Waits for the whole batch at once, so that a silent broker costs one timeout and not one per message. */
    private static void awaitAll(List<CorrelationData> confirmations) {
        var all = confirmations.stream().map(CorrelationData::getFuture).toArray(CompletableFuture[]::new);
        try {
            CompletableFuture.allOf(all).get(CONFIRM_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            // Whatever wasn't confirmed stays in the outbox.
        }
    }

    /** Nobody has to follow a changed order, but a dispatch must have reached its queue. */
    private static boolean isStored(OutboxMessage message, CorrelationData confirmation) {
        var future = confirmation.getFuture();
        if (!future.isDone()
                || future.isCompletedExceptionally()
                || !future.join().ack()) return false;
        return confirmation.getReturned() == null || message.eventType.equals(OrdersApi.ORDER_CHANGED);
    }
}
