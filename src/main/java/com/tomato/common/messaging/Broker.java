package com.tomato.common.messaging;

import org.springframework.amqp.core.*;
import org.springframework.context.annotation.*;

/** The exchange that all events go through. */
@Configuration
public class Broker {
    public static final String EXCHANGE = "tomato.events";
    public static final String DEAD_LETTERS = "tomato.dead";

    @Bean
    TopicExchange events() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    public static Binding bind(Queue queue, String eventType) {
        return BindingBuilder.bind(queue)
                .to(new TopicExchange(EXCHANGE, true, false))
                .with(eventType);
    }
}
