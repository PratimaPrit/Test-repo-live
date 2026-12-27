package com.tomato.fulfillment.domain;

import com.tomato.common.messaging.Broker;
import org.springframework.amqp.core.*;
import org.springframework.context.annotation.*;

/** The queues for dispatch. */
@Configuration
class DispatchQueueConfig {
    static final String DISPATCH_QUEUE = "fulfillment.dispatch";
    private static final String FAILED_QUEUE = "tomato.dead.fulfillment";

    @Bean
    Declarables dispatchQueues() {
        var dispatch = QueueBuilder.durable(DISPATCH_QUEUE)
                .quorum()
                .deadLetterExchange(Broker.DEAD_LETTERS)
                .build();
        var deadLetters = new FanoutExchange(Broker.DEAD_LETTERS, true, false);
        var failed = new Queue(FAILED_QUEUE, true);
        return new Declarables(
                dispatch,
                deadLetters,
                failed,
                Broker.bind(dispatch, OrderJournal.DISPATCH),
                BindingBuilder.bind(failed).to(deadLetters));
    }
}
