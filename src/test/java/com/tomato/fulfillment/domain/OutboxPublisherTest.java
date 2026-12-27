package com.tomato.fulfillment.domain;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.tomato.common.messaging.Broker;
import com.tomato.fulfillment.OrdersApi;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.*;

class OutboxPublisherTest {
    enum Broken {
        NO,
        NO_QUEUE,
        REFUSED
    }

    final OutboxRepository outbox = mock(OutboxRepository.class);
    final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    final Map<String, Broken> broken = new HashMap<>();

    @BeforeEach
    void broker() {
        when(rabbit.invoke(any()))
                .thenAnswer(call -> call.<RabbitOperations.OperationsCallback<?>>getArgument(0)
                        .doInRabbit(rabbit));
        doAnswer(call -> {
                    String type = call.getArgument(1);
                    Message message = call.getArgument(2);
                    CorrelationData data = call.getArgument(3);
                    var state = broken.getOrDefault(data.getId(), Broken.NO);
                    if (state == Broken.NO_QUEUE)
                        data.setReturned(new ReturnedMessage(message, 312, "NO_ROUTE", Broker.EXCHANGE, type));
                    data.getFuture().complete(new CorrelationData.Confirm(state != Broken.REFUSED, null));
                    return null;
                })
                .when(rabbit)
                .send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }

    OutboxMessage message(String type, Broken state) {
        var message = new OutboxMessage(type, UUID.randomUUID());
        message.id = UUID.randomUUID();
        broken.put(message.id.toString(), state);
        return message;
    }

    void waiting(List<OutboxMessage> first, List<OutboxMessage> second) {
        when(outbox.findByPublishedAtIsNullOrderByCreatedAt(any())).thenReturn(first, second);
        new OutboxPublisher(outbox, rabbit).publish();
    }

    static List<UUID> ids(List<OutboxMessage> messages) {
        return messages.stream().map(message -> message.id).toList();
    }

    @Test
    void onlyWhatTheBrokerStoredLeavesTheOutbox() {
        var dispatch = message(OrderJournal.DISPATCH, Broken.NO);
        var nobodyFollows = message(OrdersApi.ORDER_CHANGED, Broken.NO_QUEUE);
        var lostDispatch = message(OrderJournal.DISPATCH, Broken.NO_QUEUE);
        var refused = message(OrdersApi.ORDER_CHANGED, Broken.REFUSED);
        waiting(List.of(lostDispatch, dispatch, refused, nobodyFollows), List.of());
        verify(outbox).published(eq(ids(List.of(dispatch, nobodyFollows))), any());
        verify(outbox, times(1)).published(any(), any());
    }

    @Test
    void aFullBatchIsFollowedByTheNextOneAtOnce() {
        var full = Stream.generate(() -> message(OrderJournal.DISPATCH, Broken.NO))
                .limit(200)
                .toList();
        var rest = List.of(message(OrderJournal.DISPATCH, Broken.NO));
        waiting(full, rest);
        verify(outbox).published(eq(ids(full)), any());
        verify(outbox).published(eq(ids(rest)), any());
    }

    @Test
    void nothingLeavesTheOutboxWhileTheBrokerIsDown() {
        doThrow(new AmqpConnectException(new java.net.ConnectException()))
                .when(rabbit)
                .invoke(any());
        waiting(List.of(message(OrderJournal.DISPATCH, Broken.NO)), List.of());
        verify(outbox, never()).published(any(), any());
    }
}
