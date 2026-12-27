package com.tomato.fulfillment.domain;

import com.tomato.common.*;
import com.tomato.fulfillment.OrderMessage;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.*;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the dispatch from the queue. */
@Component
class DispatchWorker {
    private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);
    private final DispatchService dispatchService;
    private final OrderRepository orders;
    private final OfferRepository offers;

    DispatchWorker(DispatchService dispatchService, OrderRepository orders, OfferRepository offers) {
        this.dispatchService = dispatchService;
        this.orders = orders;
        this.offers = offers;
    }

    @RabbitListener(queues = DispatchQueueConfig.DISPATCH_QUEUE)
    void receive(Message message) {
        var news = Json.read(new String(message.getBody(), StandardCharsets.UTF_8), OrderMessage.class);
        dispatchService.dispatch(news.data().order_id());
    }

    @Scheduled(fixedDelay = 1000)
    void expireOffers() {
        offers.expired().forEach(offer -> attempt("expiry", offer, dispatchService::expire));
    }

    @Scheduled(fixedDelay = 1000)
    void retryWaitingOrders() {
        orders.dueForDispatch(Times.now()).forEach(order -> attempt("retry", order, dispatchService::retry));
    }

    /** Runs the work for every order. */
    private static void attempt(String job, UUID id, Consumer<UUID> work) {
        try {
            work.accept(id);
        } catch (RuntimeException e) {
            log.warn("Dispatch {} of {} deferred: {}", job, id, e.getClass().getSimpleName());
        }
    }
}
