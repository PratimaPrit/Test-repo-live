package com.tomato.fulfillment.domain;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.tomato.common.messaging.Broker;
import com.tomato.fulfillment.OrdersApi;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class OutboxPublisherTest {
    /** Publishes a message that no queue wants. */
    void publishUnroutable(String type) throws Exception {
        var rabbit = mock(RabbitTemplate.class);
        doAnswer(call -> {
                    CorrelationData data = call.getArgument(3);
                    data.setReturned(new ReturnedMessage(call.getArgument(2), 312, "NO_ROUTE", Broker.EXCHANGE, type));
                    data.getFuture().complete(new CorrelationData.Confirm(true, null));
                    return null;
                })
                .when(rabbit)
                .send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        var message = new OutboxMessage(type, UUID.randomUUID(), Map.of());
        message.id = UUID.randomUUID();
        new OutboxPublisher(null, rabbit).send(message);
    }

    @Test
    void aChangeNobodyFollowsDoesNotHoldUpDispatch() {
        assertDoesNotThrow(() -> publishUnroutable(OrdersApi.ORDER_CHANGED));
        assertThrows(IllegalStateException.class, () -> publishUnroutable(OrderJournal.DISPATCH));
    }
}
