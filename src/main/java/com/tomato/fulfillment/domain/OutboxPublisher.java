package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.common.messaging.Broker;
import com.tomato.fulfillment.OrdersApi;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.slf4j.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends the saved messages to RabbitMQ. */
@Component
class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private final OutboxRepository outbox;
    private final RabbitTemplate rabbit;

    OutboxPublisher(OutboxRepository outbox, RabbitTemplate rabbit) {
        this.outbox = outbox;
        this.rabbit = rabbit;
    }

    @Scheduled(fixedDelay = 250)
    void publish() {
        for (var message : outbox.findTop50ByPublishedAtIsNullOrderByCreatedAt()) {
            try {
                send(message);
                outbox.published(message.id, Times.now());
            } catch (Exception e) {
                log.warn("Outbox deferred: {}", e.getClass().getSimpleName());
                return;
            }
        }
    }

    /** Sends a message and waits for the confirmation. */
    void send(OutboxMessage message) throws Exception {
        String id = message.id.toString();
        var body = Json.map("id", id, "type", message.eventType, "data", message.payload);
        var amqpMessage = MessageBuilder.withBody(Json.write(body).getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json")
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(id)
                .build();
        var correlation = new CorrelationData(id);
        rabbit.send(Broker.EXCHANGE, message.eventType, amqpMessage, correlation);
        boolean stored = correlation.getFuture().get(5, TimeUnit.SECONDS).isAck();
        boolean wanted = correlation.getReturned() == null || message.eventType.equals(OrdersApi.ORDER_CHANGED);
        if (!stored || !wanted) throw new IllegalStateException("Message not durably routed");
    }
}
