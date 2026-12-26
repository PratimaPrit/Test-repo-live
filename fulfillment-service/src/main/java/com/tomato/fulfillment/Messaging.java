package com.tomato.fulfillment;

import com.tomato.common.*;
import org.springframework.context.annotation.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import java.nio.charset.StandardCharsets;

@Configuration
class Messaging {
 @Bean TopicExchange events(){return Broker.exchange();}
 @Bean Declarables queues(){var dispatch=Broker.queue("fulfillment.dispatch");var payments=Broker.queue("fulfillment.payments");var dead=new FanoutExchange("tomato.dead",true,false);var dlq=new Queue("tomato.dead.fulfillment",true);return new Declarables(dispatch,payments,dead,dlq,Broker.bind(dispatch,"order.dispatch"),Broker.bind(payments,"payment.*"),Broker.bind(payments,"refund.*"),BindingBuilder.bind(dlq).to(dead));}
}
@Component
class FulfillmentOutbox {
 private final OrderService orders;private final RabbitTemplate rabbit;
 FulfillmentOutbox(OrderService orders,RabbitTemplate rabbit){this.orders=orders;this.rabbit=rabbit;}
 @Scheduled(fixedDelay=250) void publish(){for(var e:orders.db.rows("SELECT * FROM outbox WHERE published_at IS NULL ORDER BY created_at LIMIT 50")){try{Broker.publish(rabbit,e);orders.db.update("UPDATE outbox SET published_at=clock_timestamp() WHERE id=?::uuid",e.get("id"));}catch(Exception ex){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Outbox publish deferred: {}",ex.getClass().getSimpleName());break;}}}
 @RabbitListener(queues="fulfillment.payments") void payment(Message message){orders.paymentEvent(Json.read(new String(message.getBody(),StandardCharsets.UTF_8)));}
}
@Component @ConditionalOnProperty(name="WORKER_MODE",havingValue="true")
class DispatchWorker {
 private final DispatchService dispatch;private final OrderService orders;
 DispatchWorker(DispatchService dispatch,OrderService orders){this.dispatch=dispatch;this.orders=orders;}
 @RabbitListener(queues="fulfillment.dispatch") void receive(Message message){var event=Json.read(new String(message.getBody(),StandardCharsets.UTF_8));dispatch.dispatch(Json.text(Json.object(event.get("data")),"order_id"));}
 @Scheduled(fixedDelay=1000) void expire(){for(var f:orders.db.rows("SELECT id FROM offers WHERE status='PENDING' AND expires_at<=clock_timestamp() ORDER BY expires_at LIMIT 100")){try{dispatch.expire(Json.str(f.get("id")));}catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Offer expiry deferred: {}",e.getClass().getSimpleName());}}}
 @Scheduled(fixedDelay=1000) void retry(){for(var o:orders.db.rows("SELECT id FROM orders WHERE status='READY' AND rider_id IS NULL AND next_dispatch_at<=clock_timestamp() ORDER BY next_dispatch_at LIMIT 100")){orders.locked(Json.str(o.get("id")),current->{if("READY".equals(current.get("status"))&&current.get("rider_id")==null&&orders.db.rows("SELECT id FROM offers WHERE order_id=?::uuid AND status='PENDING'",current.get("id")).isEmpty()){orders.db.update("UPDATE orders SET next_dispatch_at=clock_timestamp()+interval '5 seconds' WHERE id=?::uuid",current.get("id"));orders.db.outbox("order.dispatch",Json.str(current.get("id")),Json.map("order_id",current.get("id")));}return null;});}}
}
