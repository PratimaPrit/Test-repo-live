package com.tomato.tracking.web;

import com.tomato.common.Json;
import com.tomato.common.messaging.Broker;
import com.tomato.fulfillment.*;
import com.tomato.location.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.*;

/** Passes order changes and rider positions to the tracking connections. */
@Configuration
class TrackingNewsConfig {
    @Bean
    Queue orderChangesQueue() {
        return new Queue("tracking.order.changed." + UUID.randomUUID(), false, true, true);
    }

    @Bean
    Binding orderChangesBinding(Queue orderChangesQueue) {
        return Broker.bind(orderChangesQueue, OrdersApi.ORDER_CHANGED);
    }

    @Bean
    SimpleMessageListenerContainer orderChangesListener(
            ConnectionFactory connectionFactory, Queue orderChangesQueue, TrackingSocketHandler handler) {
        var container = new SimpleMessageListenerContainer(connectionFactory);
        container.setQueues(orderChangesQueue);
        container.setMessageListener(message -> handler.orderChanged(
                read(message.getBody(), OrderMessage.class).data().order_id()));
        return container;
    }

    @Bean
    RedisMessageListenerContainer riderPositionsListener(
            RedisConnectionFactory connectionFactory, TrackingSocketHandler handler) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                (message, pattern) -> handler.riderMoved(
                        read(message.getBody(), RiderMoved.class).rider_id()),
                new ChannelTopic(RiderLocations.CHANNEL));
        return container;
    }

    private static <T> T read(byte[] body, Class<T> type) {
        return Json.read(new String(body, StandardCharsets.UTF_8), type);
    }
}
